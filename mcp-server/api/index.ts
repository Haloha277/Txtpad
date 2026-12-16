import { handleAppRequest } from '../src/server/app.js';

// Single Vercel Serverless Function entrypoint handling all MCP, OAuth,
// Well-Known discovery, Health, and Android Remote Bridge routes.
// Using api/index.ts + catch-all rewrite ensures multi-segment paths such as
// /api/bridge/pair and /.well-known/oauth-authorization-server work reliably
// on Vercel while consuming only 1 Serverless Function (Hobby plan safe).
export const config = {
  maxDuration: 30,
};

export function normalizeVercelRewrittenRequest(req: Request): Request {
  const url = new URL(req.url);
  const rewrittenPath = url.searchParams.get('__txtpad_path');

  if (rewrittenPath === null) {
    return req;
  }

  url.searchParams.delete('__txtpad_path');
  const normalizedPath = rewrittenPath.startsWith('/') ? rewrittenPath : `/${rewrittenPath}`;
  url.pathname = normalizedPath.replace(/^\/{2,}/, '/') || '/';

  const hasBody = req.method !== 'GET' && req.method !== 'HEAD';
  return new Request(url.toString(), {
    method: req.method,
    headers: req.headers,
    body: hasBody ? req.body : undefined,
    ...(hasBody && req.body ? { duplex: 'half' as const } : {}),
    signal: req.signal,
  });
}

export async function GET(req: Request): Promise<Response> {
  return handleAppRequest(normalizeVercelRewrittenRequest(req));
}

export async function POST(req: Request): Promise<Response> {
  return handleAppRequest(normalizeVercelRewrittenRequest(req));
}

export async function DELETE(req: Request): Promise<Response> {
  return handleAppRequest(normalizeVercelRewrittenRequest(req));
}

export async function OPTIONS(req: Request): Promise<Response> {
  return handleAppRequest(normalizeVercelRewrittenRequest(req));
}
