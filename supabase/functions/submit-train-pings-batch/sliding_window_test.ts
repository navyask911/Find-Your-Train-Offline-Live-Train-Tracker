import { InMemorySlidingWindowLimiter } from "./rate_limit.ts";

function assert(condition: unknown, message: string): asserts condition {
  if (!condition) throw new Error(message);
}

Deno.test("sliding window allows the configured burst and rejects the next request", () => {
  const limiter = new InMemorySlidingWindowLimiter(2, 1000);
  assert(limiter.check("203.0.113.4", 100).allowed, "first request should pass");
  assert(limiter.check("203.0.113.4", 200).allowed, "second request should pass");
  const blocked = limiter.check("203.0.113.4", 300);
  assert(!blocked.allowed, "third request should be blocked");
  assert(blocked.remaining === 0, "blocked decision should expose zero remaining");
  assert(blocked.retryAfterSeconds === 1, "retry-after should cover the oldest active event");
});

Deno.test("sliding window expires old events without resetting newer events", () => {
  const limiter = new InMemorySlidingWindowLimiter(2, 1000);
  assert(limiter.check("caller", 0).allowed, "first request should pass");
  assert(limiter.check("caller", 500).allowed, "second request should pass");
  assert(limiter.check("caller", 750).allowed === false, "third request should be blocked");
  assert(limiter.check("caller", 1000).allowed, "event at the window boundary should expire");
  assert(limiter.check("caller", 1100).allowed === false, "the newer event must remain in the window");
});

Deno.test("sliding windows are isolated by caller key", () => {
  const limiter = new InMemorySlidingWindowLimiter(1, 1000);
  assert(limiter.check("198.51.100.10", 100).allowed, "first caller should pass");
  assert(!limiter.check("198.51.100.10", 101).allowed, "same caller should be throttled");
  assert(limiter.check("198.51.100.11", 101).allowed, "different caller should have its own window");
});

Deno.test("tracked caller state stays within the configured memory bound", () => {
  const limiter = new InMemorySlidingWindowLimiter(1, 1000, 2);
  limiter.check("caller-1", 100);
  limiter.check("caller-2", 100);
  limiter.check("caller-3", 100);
  assert(limiter.trackedKeyCount <= 2, "tracked caller state must remain bounded");
});
