import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http';
import { Readable } from 'node:stream';
import { handleAppRequest } from './app.js';

function incomingToWebRequest(req: IncomingMessage, baseUrl: string): Request {
  const headers = new Headers();
  for (const [key, value] of Object.entries(req.headers)) {
    if (Array.isArray(value)) {
      for (const item of value) headers.append(key, item);
    } else if (typeof value === 'string') {
      headers.set(key, value);
    }
  }

  const method = req.method ?? 'GET';
  const hasBody = method !== 'GET' && method !== 'HEAD';
  const url = new URL(req.url ?? '/', baseUrl).toString();

  const controller = new AbortController();
  req.on('close', () => {
    if (!req.complete) controller.abort();
  });

  return new Request(url, {
    method,
    headers,
    body: hasBody ? (Readable.toWeb(req) as unknown as ReadableStream) : undefined,
    // @ts-expect-error duplex required by Node Fetch when streaming request bodies
    duplex: hasBody ? 'half' : undefined,
    signal: controller.signal,
  });
}

async function writeWebResponse(webRes: Response, res: ServerResponse): Promise<void> {
  const headerObj: Record<string, string | string[]> = {};
  webRes.headers.forEach((value, key) => {
    const existing = headerObj[key];
    if (existing === undefined) {
      headerObj[key] = value;
    } else if (Array.isArray(existing)) {
      existing.push(value);
    } else {
      headerObj[key] = [existing, value];
    }
  });

  res.writeHead(webRes.status, headerObj);

  if (!webRes.body) {
    res.end();
    return;
  }

  const reader = webRes.body.getReader();
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      res.write(value);
    }
  } finally {
    reader.releaseLock();
  }
  res.end();
}

export function createNodeHttpServer(defaultOrigin = 'http://127.0.0.1:8787'): Server {
  return createServer(async (req, res) => {
    try {
      const host = req.headers.host ?? new URL(defaultOrigin).host;
      const origin = `http://${host}`;
      const webReq = incomingToWebRequest(req, origin);
      const webRes = await handleAppRequest(webReq);
      await writeWebResponse(webRes, res);
    } catch (err) {
      if (!res.headersSent) {
        res.writeHead(500, { 'Content-Type': 'application/json' });
        res.end(
          JSON.stringify({
            error: 'internal_server_error',
            message: err instanceof Error ? err.message : 'Unexpected server error',
          }),
        );
      } else {
        res.end();
      }
    }
  });
}
