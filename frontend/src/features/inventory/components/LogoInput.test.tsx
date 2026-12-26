// @vitest-environment jsdom
import { useState } from 'react'
import { App } from 'antd'
import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { readLogo } from '../logoImage'
import { LogoInput } from './LogoInput'

vi.mock('../logoImage', () => ({ readLogo: vi.fn() }))
beforeEach(() => {
  vi.mocked(readLogo).mockReset()
  vi.stubGlobal('matchMedia', () => ({ matches: false, addEventListener() {}, removeEventListener() {}, addListener() {}, removeListener() {} }))
})
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function Field() {
  const [value, setValue] = useState('')
  return <LogoInput value={value} onChange={setValue} />
}
const pickFile = (container: HTMLElement) =>
  fireEvent.change(container.querySelector('input[type=file]')!, { target: { files: [new File(['x'], 'logo.png', { type: 'image/png' })] } })

test('previews the picked image and lets the owner remove it', async () => {
  vi.mocked(readLogo).mockResolvedValue('data:image/webp;base64,AAAA')
  const { container } = render(<App><Field /></App>)
  pickFile(container)
  expect((await screen.findByAltText<HTMLImageElement>('Logo đang chọn')).src).toBe('data:image/webp;base64,AAAA')
  fireEvent.click(screen.getByRole('button', { name: 'Gỡ logo' }))
  expect(screen.queryByAltText('Logo đang chọn')).toBeNull()
})

test('tells the owner when the file is not a readable image', async () => {
  vi.mocked(readLogo).mockRejectedValue(new Error('Không đọc được ảnh này.'))
  const { container } = render(<App><Field /></App>)
  pickFile(container)
  await screen.findByText('Không đọc được ảnh này.')
  expect(screen.queryByAltText('Logo đang chọn')).toBeNull()
})
