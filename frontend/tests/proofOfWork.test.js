import { createHash } from 'node:crypto'
import { describe, expect, it } from 'vitest'
import { leadingZeroBits, sha256Hex, sha256Words, solveChallenge } from '../src/proofOfWork'

describe('proofOfWork', () => {
  it('computes SHA-256 like the reference implementation (same vector as the backend)', () => {
    expect(sha256Hex('abc')).toBe('ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad')
    for (const text of ['', 'a'.repeat(55), 'b'.repeat(56), 'c'.repeat(64), 'x.1700000000.18.sig:123456', 'é漢字']) {
      expect(sha256Hex(text)).toBe(createHash('sha256').update(text, 'utf8').digest('hex'))
    }
  })

  it('counts leading zero bits across words', () => {
    expect(leadingZeroBits([0x80000000])).toBe(0)
    expect(leadingZeroBits([0x0000ffff])).toBe(16)
    expect(leadingZeroBits([0, 0x10000000])).toBe(35)
  })

  it('finds a nonce whose hash has the required leading zero bits', async () => {
    const challenge = 'abc.1700000000.10.sig'
    const nonce = await solveChallenge(challenge, 10, { batch: 50 })
    expect(leadingZeroBits(sha256Words(`${challenge}:${nonce}`))).toBeGreaterThanOrEqual(10)
    const hash = createHash('sha256').update(`${challenge}:${nonce}`).digest()
    expect(hash[0]).toBe(0)
    expect(hash[1] >> 6).toBe(0)
    // Premier nonce valable : tous les précédents échouent.
    for (let n = 0; n < Number(nonce); n++) {
      expect(leadingZeroBits(sha256Words(`${challenge}:${n}`))).toBeLessThan(10)
    }
    expect(await solveChallenge(challenge, 0)).toBe('0')
  })
})
