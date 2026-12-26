import { expect, test } from 'vitest'
import { fitLogo } from './logoImage'

test('shrinks big photos to fit 256px and keeps the ratio', () => {
  expect(fitLogo(4000, 3000)).toEqual({ width: 256, height: 192 })
  expect(fitLogo(300, 1200)).toEqual({ width: 64, height: 256 })
  expect(fitLogo(5000, 3)).toEqual({ width: 256, height: 1 })
})

test('never enlarges a small logo', () => {
  expect(fitLogo(120, 40)).toEqual({ width: 120, height: 40 })
})
