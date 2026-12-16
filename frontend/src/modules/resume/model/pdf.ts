import type { ResumePdf } from '../api/client'

export function pdfSummary(pdf: Pick<ResumePdf, 'pages' | 'lastPageLines'>) {
  if (!pdf.pages) return ''
  const pages = '共 ' + pdf.pages + ' 页'
  if (pdf.pages === 1 || !pdf.lastPageLines || pdf.lastPageLines > 5) return pages
  return pages + '，末页仅 ' + pdf.lastPageLines + ' 行。可尝试紧凑排版或精简经历。'
}

/** Revoke only this download's URL, independently of the persistent editor preview. */
export function startPdfDownload(pdf: ResumePdf, name: string) {
  const link = document.createElement('a')
  const url = URL.createObjectURL(pdf.blob)
  try {
    link.href = url
    link.download = (name.trim() || '个人简历').replace(/[\\/:*?"<>|]/g, '-') + '.pdf'
    link.click()
  } finally {
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  }
}
