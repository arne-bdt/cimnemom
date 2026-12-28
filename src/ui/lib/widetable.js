// [impl->dsn~ui-wide-tables~2]
/** The sides of a wide table where more columns are. */
export const hiddenSides = ({ scrollLeft, scrollWidth, clientWidth }) => ({ left: scrollLeft > 1, right: scrollWidth - clientWidth - scrollLeft > 1 })

/**
 * Follow the position and the size of a table.
 * @param tell gets the sides after each change
 * @returns a function that ends this
 */
export function watchSides(node, tell) {
  let last = { left: false, right: false }
  const look = () => {
    const next = hiddenSides(node)
    if (next.left !== last.left || next.right !== last.right) tell(last = next)
  }
  const observer = new ResizeObserver(look)
  observer.observe(node)
  observer.observe(node.firstElementChild)
  node.addEventListener('scroll', look, { passive: true })
  return () => { observer.disconnect(); node.removeEventListener('scroll', look) }
}
