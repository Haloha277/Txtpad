import { handleAppRequest } from '../../src/server/app.js';

export async function GET(req: Request): Promise<Response> {
  return handleAppRequest(req);
}

export async function POST(req: Request): Promise<Response> {
  return handleAppRequest(req);
}

export async function OPTIONS(req: Request): Promise<Response> {
  return handleAppRequest(req);
}
