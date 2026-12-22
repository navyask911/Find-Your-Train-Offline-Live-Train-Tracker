const MAX_COMPRESSED_BYTES = 1024 * 1024
const MAX_UNCOMPRESSED_BYTES = 4 * 1024 * 1024
const MAX_ROWS = 100

async function readBounded(stream: ReadableStream<Uint8Array>, maximum: number): Promise<Uint8Array> {
  const reader = stream.getReader()
  const chunks: Uint8Array[] = []
  let total = 0
  try {
    while (true) {
      const result = await reader.read()
      if (result.done) break
      total += result.value.byteLength
      if (total > maximum) {
        await reader.cancel()
        throw new Error("Expanded batch exceeds the decompression limit.")
      }
      chunks.push(result.value)
    }
  } finally {
    reader.releaseLock()
  }
  const combined = new Uint8Array(total)
  let offset = 0
  for (const chunk of chunks) {
    combined.set(chunk, offset)
    offset += chunk.byteLength
  }
  return combined
}

Deno.serve(async (request: Request) => {
  if (request.method !== "POST") {
    return new Response("Method not allowed", { status: 405 })
  }
  if (request.headers.get("content-encoding")?.toLowerCase() !== "gzip") {
    return new Response("Expected a gzip-compressed JSON request.", { status: 415 })
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL")
  const publicKey = request.headers.get("apikey") ?? ""
  if (!supabaseUrl || !publicKey.startsWith("sb_publishable_")) {
    return new Response("A project publishable API key is required.", { status: 401 })
  }

  try {
    const declaredLength = Number(request.headers.get("content-length") ?? "0")
    if (Number.isFinite(declaredLength) && declaredLength > MAX_COMPRESSED_BYTES) {
      return new Response("Compressed batch exceeds the request limit.", { status: 413 })
    }
    if (!request.body) {
      return new Response("Missing gzip request body.", { status: 400 })
    }

    let compressed: Uint8Array
    try {
      compressed = await readBounded(request.body, MAX_COMPRESSED_BYTES)
    } catch {
      return new Response("Compressed batch exceeds the request limit.", { status: 413 })
    }
    if (compressed.byteLength === 0) {
      return new Response("Compressed batch is empty.", { status: 400 })
    }

    const compressedBuffer = compressed.buffer.slice(
      compressed.byteOffset,
      compressed.byteOffset + compressed.byteLength,
    ) as ArrayBuffer
    const decompressedStream = new Blob([compressedBuffer]).stream()
      .pipeThrough(new DecompressionStream("gzip"))
    let decoded: Uint8Array
    try {
      decoded = await readBounded(decompressedStream, MAX_UNCOMPRESSED_BYTES)
    } catch {
      return new Response("Expanded batch exceeds the decompression limit.", { status: 413 })
    }
    const payload = JSON.parse(new TextDecoder().decode(decoded))
    if (
      payload?.v !== 1 ||
      typeof payload?.b !== "string" ||
      !Array.isArray(payload?.g) ||
      payload.g.length === 0
    ) {
      return new Response("Invalid batch envelope.", { status: 400 })
    }

    let rows = 0
    for (const group of payload.g) {
      if (
        typeof group?.n !== "string" ||
        !Number.isInteger(group?.m) ||
        !Number.isInteger(group?.l) ||
        !Array.isArray(group?.t) ||
        !Array.isArray(group?.c) ||
        !Array.isArray(group?.p) ||
        group.t.length === 0 ||
        group.t.length !== group.c.length ||
        group.t.length !== group.p.length
      ) {
        return new Response("Invalid compact group.", { status: 400 })
      }
      rows += group.t.length
    }
    if (rows < 1 || rows > MAX_ROWS) {
      return new Response("Batch row limit exceeded.", { status: 413 })
    }

    const rpcUrl = supabaseUrl.replace(/\/$/, "") + "/rest/v1/rpc/submit_train_pings_batch"
    const rpc = await fetch(rpcUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "apikey": publicKey,
      },
      body: JSON.stringify({ p_payload: payload }),
    })
    const body = rpc.ok
      ? await rpc.text()
      : JSON.stringify({ error: "Batch submission was rejected." })
    return new Response(body, {
      status: rpc.status,
      headers: { "Content-Type": "application/json", "Cache-Control": "no-store" },
    })
  } catch (_error) {
    return new Response("Could not decode or submit the compressed batch.", { status: 400 })
  }
})
