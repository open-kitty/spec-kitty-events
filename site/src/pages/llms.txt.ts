import { llmsTxtRoute } from '@open-kitty/doc-toolkit/routes';

export const GET = llmsTxtRoute({
  title: 'spec-kitty-events',
  description: 'The canonical TeamSpace event vocabulary: CloudEvents envelopes, the status-diary reducer, producer row schemas and the total order.',
  // Read relative to the site root (site/), the folder the build runs from.
  preamble: { file: 'src/llms-preamble.md' },
});
