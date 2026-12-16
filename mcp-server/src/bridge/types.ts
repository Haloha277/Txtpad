import { z } from 'zod';

export const BRIDGE_ACTIONS = [
  'list_documents',
  'search_documents',
  'read_document',
  'create_document',
  'update_document',
  'append_document',
  'rename_document',
] as const;

export type BridgeAction = (typeof BRIDGE_ACTIONS)[number];

export const BRIDGE_ERROR_CODES = [
  'DEVICE_OFFLINE',
  'DEVICE_NOT_PAIRED',
  'BRIDGE_TIMEOUT',
  'BRIDGE_DISCONNECTED',
  'DOCUMENT_LOCKED',
  'NOT_FOUND',
  'CONFLICT',
  'PERMISSION_DENIED',
  'VALIDATION_ERROR',
  'STORAGE_ERROR',
] as const;

export type BridgeErrorCode = (typeof BRIDGE_ERROR_CODES)[number];

export class BridgeError extends Error {
  constructor(
    public readonly code: BridgeErrorCode,
    message: string,
    public readonly httpStatus: number = 400,
    public readonly retryable: boolean = false,
  ) {
    super(message);
    this.name = 'BridgeError';
  }
}

export const documentSummarySchema = z.object({
  id: z.string().min(1),
  name: z.string().min(1),
  extension: z.string().default('txt'),
  folder: z.string().nullable().optional(),
  tags: z.array(z.string()).default([]),
  updatedAt: z.string(),
  sizeBytes: z.number().int().nonnegative(),
  isFavorite: z.boolean().default(false),
  isLocked: z.boolean().default(false),
});

export type DocumentSummary = z.infer<typeof documentSummarySchema>;

export const safeDocumentIdSchema = z
  .string()
  .trim()
  .min(1, 'documentId is required')
  .max(128, 'documentId is too long')
  .regex(/^[A-Za-z0-9._:-]+$/, 'documentId contains invalid characters');

export const safeDocumentNameSchema = z
  .string()
  .trim()
  .min(1, 'Document name is required')
  .max(180, 'Document name must be at most 180 characters')
  .refine(
    (name) => !name.includes('/') && !name.includes('\\') && !name.includes('..'),
    'Document name cannot contain path separators or traversal sequences',
  );

export const listDocumentsInputSchema = z.object({
  folder: z.string().trim().max(120).optional(),
  tag: z.string().trim().max(64).optional(),
  favoritesOnly: z.boolean().optional().default(false),
  includeLocked: z.boolean().optional().default(true),
  limit: z.number().int().min(1).max(100).optional().default(50),
  cursor: z.string().max(128).optional(),
});

export const searchDocumentsInputSchema = z.object({
  query: z.string().trim().min(1, 'Search query is required').max(200),
  searchContent: z.boolean().optional().default(true),
  includeSnippet: z.boolean().optional().default(true),
  folder: z.string().trim().max(120).optional(),
  tag: z.string().trim().max(64).optional(),
  limit: z.number().int().min(1).max(50).optional().default(20),
});

export const readDocumentInputSchema = z.object({
  documentId: safeDocumentIdSchema,
});

export const createDocumentInputSchema = z.object({
  name: safeDocumentNameSchema,
  content: z.string().max(500_000, 'Content exceeds maximum allowed length (500,000 chars)'),
  folder: z.string().trim().max(120).optional(),
  tags: z.array(z.string().trim().min(1).max(40)).max(20).optional(),
});

export const updateDocumentInputSchema = z.object({
  documentId: safeDocumentIdSchema,
  content: z.string().max(500_000, 'Content exceeds maximum allowed length (500,000 chars)'),
  expectedUpdatedAt: z.string().max(64).optional(),
});

export const appendDocumentInputSchema = z.object({
  documentId: safeDocumentIdSchema,
  content: z.string().min(1, 'Append content cannot be empty').max(200_000),
  separator: z.string().max(16).optional().default('\n'),
});

export const renameDocumentInputSchema = z.object({
  documentId: safeDocumentIdSchema,
  newName: safeDocumentNameSchema,
});

export interface BridgeCommandEnvelope {
  requestId: string;
  userId: string;
  deviceId: string;
  action: BridgeAction;
  payload: Record<string, unknown>;
  idempotencyKey?: string;
  createdAt: number;
  expiresAt: number;
  attempt: number;
}

export const bridgeResponsePayloadSchema = z.object({
  requestId: z.string().min(8).max(128),
  ok: z.boolean(),
  data: z.unknown().optional(),
  error: z
    .object({
      code: z.enum(BRIDGE_ERROR_CODES),
      message: z.string().min(1).max(500),
      retryable: z.boolean().optional(),
    })
    .optional(),
});

export type BridgeResponsePayload = z.infer<typeof bridgeResponsePayloadSchema>;

export const pairDeviceSchema = z.object({
  userId: z
    .string()
    .trim()
    .min(3)
    .max(64)
    .regex(/^[A-Za-z0-9._:-]+$/),
  deviceId: z
    .string()
    .trim()
    .min(3)
    .max(64)
    .regex(/^[A-Za-z0-9._:-]+$/),
  deviceName: z.string().trim().min(1).max(80).optional().default('TxtPad Android'),
  appVersion: z.string().trim().max(32).optional(),
});

export const heartbeatSchema = z.object({
  unlockedDocumentIds: z.array(z.string().max(128)).max(100).optional(),
  appVersion: z.string().trim().max(32).optional(),
});

export interface DeviceTokenPayload {
  typ: 'device';
  jti: string;
  userId: string;
  deviceId: string;
  deviceName: string;
  iat: number;
  exp: number;
}

export interface DeviceStatusRecord {
  userId: string;
  deviceId: string;
  deviceName: string;
  appVersion?: string;
  lastHeartbeatAt: number;
  pairedAt: number;
  online: boolean;
}
