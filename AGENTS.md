# Repository guidance for coding agents

## Javadoc for public APIs

- By default, add Javadoc when introducing a public class or other public type (such as an interface, record, or enum), or a public API member. When changing an existing public API, update its Javadoc to match the new behavior, and add it if missing.
- Document what callers need to use the API correctly: the contract, parameter and return semantics, units or coordinate spaces, ownership, side effects, lifecycle and thread restrictions, and exceptions where applicable. Do not restate the signature or add placeholder comments.
- For overrides, use inherited Javadoc only when the inherited contract applies without qualification. Document any additional requirements or behavior on the override.

## Public documentation style

- Write public-facing documentation in positive, direct terms: explain what developers can do, where to start, and how to use the capability.
- Do not add disclaimers, defensive boilerplate, or lists of what a page or API is not. State concrete prerequisites and usage conditions as actionable setup guidance.
- Keep the same approach in every language version.
