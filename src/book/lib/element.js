/** Make an HTML element. Text stays text: it can never become HTML. */
export function element(name, properties = {}, ...children) {
  const node = Object.assign(document.createElement(name), properties)
  node.append(...children)
  return node
}
