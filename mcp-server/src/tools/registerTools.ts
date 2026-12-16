import type { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js';
import type { CallToolResult } from '@modelcontextprotocol/sdk/types.js';
import { z } from 'zod';
import { getRemoteBridge } from '../bridge/commandBus.js';
import {
  appendDocumentInputSchema,
  BridgeError,
  createDocumentInputSchema,
  documentSummarySchema,
  listDocumentsInputSchema,
  readDocumentInputSchema,
  renameDocumentInputSchema,
  searchDocumentsInputSchema,
  updateDocumentInputSchema,
} from '../bridge/types.js';

interface AuthExtra {
  authInfo?: {
    token?: string;
    clientId?: string;
    scopes?: string[];
    extra?: Record<string, unknown>;
  };
}

function requireUserAndScope(
  extra: AuthExtra,
  requiredScope: 'txtpad:read' | 'txtpad:write',
): { userId: string; clientId?: string } {
  const authInfo = extra.authInfo;
  if (!authInfo) {
    throw new BridgeError(
      'PERMISSION_DENIED',
      'Authentication required to access TxtPad documents.',
      401,
    );
  }

  const scopes = authInfo.scopes ?? [];
  if (!scopes.includes(requiredScope)) {
    throw new BridgeError(
      'PERMISSION_DENIED',
      `Missing required OAuth scope: ${requiredScope}`,
      403,
    );
  }

  const userId = authInfo.extra?.userId;
  if (typeof userId !== 'string' || !userId) {
    throw new BridgeError(
      'PERMISSION_DENIED',
      'Authenticated token does not carry a valid userId.',
      401,
    );
  }

  return {
    userId,
    clientId: authInfo.clientId,
  };
}

function formatToolError(err: unknown): CallToolResult {
  if (err instanceof BridgeError) {
    return {
      isError: true,
      content: [
        {
          type: 'text',
          text: JSON.stringify({
            error: err.code,
            message: err.message,
          }),
        },
      ],
    };
  }

  const message = err instanceof Error ? err.message : 'Unexpected server error.';
  return {
    isError: true,
    content: [
      {
        type: 'text',
        text: JSON.stringify({
          error: 'INTERNAL_ERROR',
          message,
        }),
      },
    ],
  };
}

export function registerTxtPadTools(server: McpServer): void {
  // 1. list_documents
  server.registerTool(
    'list_documents',
    {
      title: 'List TxtPad Documents',
      description:
        'Lists local .txt documents stored on the user\'s paired TxtPad Android device. Returns metadata only (id, name, folder, tags, updatedAt, sizeBytes, isLocked, isFavorite) without exposing document body text.',
      inputSchema: listDocumentsInputSchema,
      outputSchema: z.object({
        requestId: z.string(),
        documents: z.array(documentSummarySchema),
        nextCursor: z.string().nullable().optional(),
        totalCount: z.number().int().nonnegative().optional(),
      }),
      annotations: {
        readOnlyHint: true,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      try {
        const { userId, clientId } = requireUserAndScope(extra as AuthExtra, 'txtpad:read');
        const result = await getRemoteBridge().dispatchCommand<{
          documents: unknown[];
          nextCursor?: string | null;
          totalCount?: number;
        }>({
          userId,
          clientId,
          action: 'list_documents',
          payload: args,
        });

        const payload = {
          requestId: result.requestId,
          documents: result.data?.documents ?? [],
          nextCursor: result.data?.nextCursor ?? null,
          totalCount: result.data?.totalCount,
        };

        return {
          content: [{ type: 'text', text: JSON.stringify(payload) }],
          structuredContent: payload,
        };
      } catch (err) {
        return formatToolError(err);
      }
    },
  );

  // 2. search_documents
  server.registerTool(
    'search_documents',
    {
      title: 'Search TxtPad Documents',
      description:
        'Searches local .txt documents on the user\'s TxtPad Android device by filename and/or local text content. Locked or encrypted documents never expose content snippets.',
      inputSchema: searchDocumentsInputSchema,
      outputSchema: z.object({
        requestId: z.string(),
        query: z.string(),
        matches: z.array(
          documentSummarySchema.extend({
            snippet: z.string().nullable().optional(),
            matchedIn: z.enum(['name', 'content', 'both']).optional(),
          }),
        ),
      }),
      annotations: {
        readOnlyHint: true,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      try {
        const { userId, clientId } = requireUserAndScope(extra as AuthExtra, 'txtpad:read');
        const result = await getRemoteBridge().dispatchCommand<{
          matches: Array<Record<string, unknown>>;
        }>({
          userId,
          clientId,
          action: 'search_documents',
          payload: args,
        });

        // Guarantee locked docs never return snippets even if a client accidentally sent one.
        const sanitizedMatches = (result.data?.matches ?? []).map((item) => {
          const isLocked = item.isLocked === true;
          return {
            ...item,
            snippet:
              !args.includeSnippet || isLocked
                ? null
                : (item.snippet ?? null),
          };
        });

        const payload = {
          requestId: result.requestId,
          query: args.query,
          matches: sanitizedMatches,
        };

        return {
          content: [{ type: 'text', text: JSON.stringify(payload) }],
          structuredContent: payload,
        };
      } catch (err) {
        return formatToolError(err);
      }
    },
  );

  // 3. read_document
  server.registerTool(
    'read_document',
    {
      title: 'Read TxtPad Document',
      description:
        'Reads the full plain-text content of a single document from the user\'s TxtPad Android device by documentId. Fails with DOCUMENT_LOCKED if the note is PIN/AES-locked on the device.',
      inputSchema: readDocumentInputSchema,
      outputSchema: z.object({
        requestId: z.string(),
        document: documentSummarySchema.extend({
          content: z.string(),
        }),
      }),
      annotations: {
        readOnlyHint: true,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      try {
        const { userId, clientId } = requireUserAndScope(extra as AuthExtra, 'txtpad:read');
        const result = await getRemoteBridge().dispatchCommand<{
          document: Record<string, unknown>;
        }>({
          userId,
          clientId,
          action: 'read_document',
          payload: args,
        });

        if (result.data?.document?.isLocked === true) {
          throw new BridgeError(
            'DOCUMENT_LOCKED',
            'This document is locked on the TxtPad device and cannot be read remotely.',
            423,
          );
        }

        const payload = {
          requestId: result.requestId,
          document: result.data.document,
        };

        return {
          content: [{ type: 'text', text: JSON.stringify(payload) }],
          structuredContent: payload,
        };
      } catch (err) {
        return formatToolError(err);
      }
    },
  );

  // 4. create_document
  server.registerTool(
    'create_document',
    {
      title: 'Create TxtPad Document',
      description:
        'Creates a new local .txt document on the user\'s TxtPad Android device with the provided filename, plain-text content, and optional folder or tags.',
      inputSchema: createDocumentInputSchema,
      outputSchema: z.object({
        requestId: z.string(),
        document: documentSummarySchema,
      }),
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: false,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      try {
        const { userId, clientId } = requireUserAndScope(extra as AuthExtra, 'txtpad:write');
        const result = await getRemoteBridge().dispatchCommand<{
          document: Record<string, unknown>;
        }>({
          userId,
          clientId,
          action: 'create_document',
          payload: args,
        });

        const payload = {
          requestId: result.requestId,
          document: result.data.document,
        };

        return {
          content: [{ type: 'text', text: JSON.stringify(payload) }],
          structuredContent: payload,
        };
      } catch (err) {
        return formatToolError(err);
      }
    },
  );

  // 5. update_document
  server.registerTool(
    'update_document',
    {
      title: 'Update TxtPad Document',
      description:
        'Replaces the full plain-text content of an existing local .txt document on the user\'s TxtPad Android device. Rejects locked documents.',
      inputSchema: updateDocumentInputSchema,
      outputSchema: z.object({
        requestId: z.string(),
        document: documentSummarySchema,
      }),
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      try {
        const { userId, clientId } = requireUserAndScope(extra as AuthExtra, 'txtpad:write');
        const result = await getRemoteBridge().dispatchCommand<{
          document: Record<string, unknown>;
        }>({
          userId,
          clientId,
          action: 'update_document',
          payload: args,
        });

        const payload = {
          requestId: result.requestId,
          document: result.data.document,
        };

        return {
          content: [{ type: 'text', text: JSON.stringify(payload) }],
          structuredContent: payload,
        };
      } catch (err) {
        return formatToolError(err);
      }
    },
  );

  // 6. append_document
  server.registerTool(
    'append_document',
    {
      title: 'Append to TxtPad Document',
      description:
        'Appends plain text to the end of an existing local .txt document on the user\'s TxtPad Android device using an optional separator (defaults to newline). Rejects locked documents.',
      inputSchema: appendDocumentInputSchema,
      outputSchema: z.object({
        requestId: z.string(),
        document: documentSummarySchema,
      }),
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: false,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      try {
        const { userId, clientId } = requireUserAndScope(extra as AuthExtra, 'txtpad:write');
        const result = await getRemoteBridge().dispatchCommand<{
          document: Record<string, unknown>;
        }>({
          userId,
          clientId,
          action: 'append_document',
          payload: args,
        });

        const payload = {
          requestId: result.requestId,
          document: result.data.document,
        };

        return {
          content: [{ type: 'text', text: JSON.stringify(payload) }],
          structuredContent: payload,
        };
      } catch (err) {
        return formatToolError(err);
      }
    },
  );

  // 7. rename_document
  server.registerTool(
    'rename_document',
    {
      title: 'Rename TxtPad Document',
      description:
        'Renames an existing local .txt document on the user\'s TxtPad Android device without altering its content. Rejects locked documents or unsafe filenames.',
      inputSchema: renameDocumentInputSchema,
      outputSchema: z.object({
        requestId: z.string(),
        document: documentSummarySchema,
      }),
      annotations: {
        readOnlyHint: false,
        destructiveHint: false,
        idempotentHint: true,
        openWorldHint: false,
      },
    },
    async (args, extra) => {
      try {
        const { userId, clientId } = requireUserAndScope(extra as AuthExtra, 'txtpad:write');
        const result = await getRemoteBridge().dispatchCommand<{
          document: Record<string, unknown>;
        }>({
          userId,
          clientId,
          action: 'rename_document',
          payload: args,
        });

        const payload = {
          requestId: result.requestId,
          document: result.data.document,
        };

        return {
          content: [{ type: 'text', text: JSON.stringify(payload) }],
          structuredContent: payload,
        };
      } catch (err) {
        return formatToolError(err);
      }
    },
  );
}
