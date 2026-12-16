# Google AI Studio Change Boundary

This document is the handoff guardrail for future Google AI Studio prompts.

## Repository baseline

The existing MCP implementation is being developed in the GitHub repository `Haloha277/Txtpad`, branch `feature/mcp-server` and follow-up branch `feature/mcp-hybrid-remote`.

Google AI Studio must inspect the current repository state before proposing or editing code. Do not assume an old export or prompt snapshot is current.

## Work already implemented in the MCP branch

- Kotlin MCP SDK and Ktor CIO dependencies.
- `TxtPadMcpServer` with a Streamable HTTP MCP endpoint bound to `127.0.0.1:8765/mcp`.
- Random bearer token for the local endpoint.
- Existing MCP tools: `list_documents`, `search_documents`, `read_document`, `create_document`, `update_document`, `append_document`, `rename_document`.
- Locked-document access denial.
- Write tools disabled by default and controlled by the TxtPad Settings toggle.
- Settings UI section named `AI Integration · MCP`.
- GitHub Actions debug APK workflow.

These are existing features. Do not recreate them, rename them, add a second MCP server, add a second MCP settings panel, or replace the repository integration.

## Remote/hybrid work boundary

The follow-up remote/hybrid MCP work belongs to the GitHub branch `feature/mcp-hybrid-remote`. It covers:
- Cloud gateway and device relay.
- Device pairing and account identity.
- Per-client OAuth/scopes/revocation.
- Optional encrypted cloud sync and conflict handling.
- Remote connection status and connected-client management in the existing Settings MCP section.

Google AI Studio should not independently implement these items unless explicitly asked to continue the same branch and after checking the latest commit. Avoid parallel competing implementations.

## What Google AI Studio may change

Only implement the separate feature request explicitly supplied by the user. Before editing:
1. Inspect the latest repository branch and commit.
2. Inspect the current source files and UI navigation.
3. List the exact files it intends to change.
4. Confirm that proposed files/features do not overlap the MCP work above.
5. Preserve the existing Kotlin/Compose architecture, repository patterns, design system, signing configuration, Gradle setup and existing behavior.
6. Add tests and run the project's available build/validation tasks.
7. Report changed files, test results, commit/branch and any remaining limitations.

## Mandatory exclusions for unrelated feature prompts

Unless the user explicitly asks otherwise, do not:
- Modify `TxtPadMcpServer.kt` or the MCP SDK/Ktor dependencies.
- Modify MCP endpoint, bearer-token, auth, relay, pairing, OAuth, cloud gateway or sync logic.
- Remove or duplicate the `AI Integration · MCP` Settings section.
- Change existing MCP tool names or their behavior.
- Bind the local MCP listener to LAN/public interfaces.
- Add a second cloud-sync provider or duplicate account/device tables.
- Change app ID, signing configs, keystore handling, or CI artifact behavior.
- Replace Room or migrate local document storage to cloud-only.

## Prompt template

"First inspect the latest state of Haloha277/Txtpad and the requested branch. Implement only this separate feature: [USER FEATURE]. The repository already has a local MCP server and a separate in-progress hybrid remote MCP workstream. Do not recreate, modify, duplicate, or remove MCP server, MCP settings, relay, gateway, pairing, OAuth, client permissions, or encrypted sync. Before editing, identify the files you will change and explain why they do not overlap those systems. Preserve existing architecture and behavior, add focused tests, run build/validation, and report exact results. If the requested feature necessarily touches an excluded MCP file or shared component, stop and explain the conflict rather than making overlapping changes."
