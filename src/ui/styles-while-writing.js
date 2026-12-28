// The development server puts the styles into the page as text, and the policy of the page rejects this. The page that a user gets keeps its strict policy.
export const stylesWhileWriting = { name: 'styles-while-writing', apply: 'serve', transformIndexHtml: (html) => html.replace("style-src 'self'", "style-src 'self' 'unsafe-inline'") }
