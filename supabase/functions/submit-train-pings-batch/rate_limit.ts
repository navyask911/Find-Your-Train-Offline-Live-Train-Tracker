export interface RateLimitDecision {
  allowed: boolean;
  limit: number;
  remaining: number;
  retryAfterSeconds: number;
}

interface WindowState {
  timestamps: number[];
  firstActiveIndex: number;
  lastSeenAtMs: number;
}

/**
 * Per-isolate sliding-window limiter.
 *
 * Edge Functions may run multiple isolates and isolates can be restarted, so
 * this is deliberately a bounded, best-effort caller throttle rather than a
 * globally consistent quota. The caller key should be a trusted proxy IP,
 * never a hardware or persistent installation identifier.
 */
export class InMemorySlidingWindowLimiter {
  private readonly windows = new Map<string, WindowState>();

  constructor(
    private readonly maximumRequests: number,
    private readonly windowMs: number,
    private readonly maximumTrackedKeys = 4096,
  ) {
    if (!Number.isInteger(maximumRequests) || maximumRequests < 1) {
      throw new Error("maximumRequests must be a positive integer.");
    }
    if (!Number.isFinite(windowMs) || windowMs < 1) {
      throw new Error("windowMs must be positive.");
    }
    if (!Number.isInteger(maximumTrackedKeys) || maximumTrackedKeys < 1) {
      throw new Error("maximumTrackedKeys must be a positive integer.");
    }
  }

  check(key: string, nowMs = Date.now()): RateLimitDecision {
    const normalizedKey = key.trim().slice(0, 128) || "unknown";
    let state = this.windows.get(normalizedKey);

    if (!state) {
      this.makeRoom(nowMs);
      state = { timestamps: [], firstActiveIndex: 0, lastSeenAtMs: nowMs };
      this.windows.set(normalizedKey, state);
    }

    const cutoff = nowMs - this.windowMs;
    while (
      state.firstActiveIndex < state.timestamps.length &&
      state.timestamps[state.firstActiveIndex] <= cutoff
    ) {
      state.firstActiveIndex += 1;
    }

    const activeCount = state.timestamps.length - state.firstActiveIndex;
    state.lastSeenAtMs = nowMs;

    // Compact the active tail occasionally so long-lived keys do not retain
    // expired timestamps indefinitely.
    if (state.firstActiveIndex > 32 && state.firstActiveIndex * 2 >= state.timestamps.length) {
      state.timestamps = state.timestamps.slice(state.firstActiveIndex);
      state.firstActiveIndex = 0;
    }

    // Refresh insertion order for bounded least-recently-used eviction.
    this.windows.delete(normalizedKey);
    this.windows.set(normalizedKey, state);

    if (activeCount >= this.maximumRequests) {
      const oldestActiveAt = state.timestamps[state.firstActiveIndex];
      const retryAfterSeconds = Math.max(
        1,
        Math.ceil((oldestActiveAt + this.windowMs - nowMs) / 1000),
      );
      return {
        allowed: false,
        limit: this.maximumRequests,
        remaining: 0,
        retryAfterSeconds,
      };
    }

    state.timestamps.push(nowMs);
    return {
      allowed: true,
      limit: this.maximumRequests,
      remaining: Math.max(0, this.maximumRequests - activeCount - 1),
      retryAfterSeconds: 0,
    };
  }

  get trackedKeyCount(): number {
    return this.windows.size;
  }

  private makeRoom(nowMs: number): void {
    if (this.windows.size < this.maximumTrackedKeys) return;

    const expiredBefore = nowMs - this.windowMs;
    for (const [key, state] of this.windows) {
      const hasActiveEvents = state.timestamps.length > state.firstActiveIndex;
      if (!hasActiveEvents && state.lastSeenAtMs <= expiredBefore) {
        this.windows.delete(key);
      }
    }

    // Bound memory under high-cardinality IP traffic. The map is maintained
    // in least-recently-used order by check().
    while (this.windows.size >= this.maximumTrackedKeys) {
      const oldestKey = this.windows.keys().next().value;
      if (oldestKey === undefined) break;
      this.windows.delete(oldestKey);
    }
  }
}
