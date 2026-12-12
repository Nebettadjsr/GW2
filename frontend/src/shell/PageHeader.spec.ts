import { describe, expect, it } from 'vitest'
import source from './PageHeader.vue?raw'

describe('PageHeader info place', () => {
  it('has a fixed 11rem width below 700px as well, so the info button appearing moves nothing on phones', () => {
    const phone = /@media \(max-width: 699\.98px\) \{([^}]*)\}/.exec(source)
    expect(phone).not.toBeNull()
    expect(phone?.[1]).toMatch(/\.page-head__info \{[^}]*width: 11rem/)
  })
})
