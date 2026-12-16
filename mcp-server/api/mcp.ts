import { handleAppRequest } from '../src/server/app.js';

export const config = {
  maxDuration: 30,
};

export async function GET(req: Request): Promise<Response> {
  return handleAppRequest(req);
}

export async function POST(req: Request): Promise<Response> {
  return handleAppRequest(req);
}

export async function DELETE(req: Request): Promise<Response> {
  return handleAppRequest(req);
}

export async function OPTIONS(req: Request): Promise<Response> {
  return handleAppRequest(req);
}
