import { createNodeHttpServer } from '../src/server/nodeAdapter.js';

const port = Number.parseInt(process.env.PORT ?? '8787', 10);
const host = process.env.HOST ?? '127.0.0.1';
const server = createNodeHttpServer(`http://${host}:${port}`);

server.listen(port, host, () => {
  console.log(`TxtPad MCP Server listening on http://${host}:${port}`);
  console.log(`MCP endpoint: http://${host}:${port}/mcp`);
  console.log(`Health endpoint: http://${host}:${port}/health`);
});
