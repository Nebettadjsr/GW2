const BROWSERS: ReadonlyArray<[string, RegExp]> = [
  ['Edge', /Edg\/([\d.]+)/], ['Opera', /OPR\/([\d.]+)/], ['Firefox', /Firefox\/([\d.]+)/],
  ['Chrome', /Chrome\/([\d.]+)/], ['Safari', /Version\/([\d.]+).*Safari/]
]
const SYSTEMS: ReadonlyArray<[string, RegExp]> = [
  ['Windows', /Windows/], ['Android', /Android/], ['iOS', /iPhone|iPad/], ['macOS', /Mac OS X/], ['Linux', /Linux/]
]

/** Browser name and version, OS and window size in CSS px; at most 300 characters. */
export function describeClient(userAgent: string = navigator.userAgent): string {
  let browser = 'Unknown browser'
  for (const [name, pattern] of BROWSERS) {
    const match = pattern.exec(userAgent)
    if (match) { browser = `${name} ${match[1]}`; break }
  }
  const system = SYSTEMS.find(([, pattern]) => pattern.test(userAgent))?.[0] ?? 'unknown OS'
  return `${browser}, ${system}, window ${window.innerWidth}x${window.innerHeight} px`.slice(0, 300)
}
