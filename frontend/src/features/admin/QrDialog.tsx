import { useEffect, useState } from 'react'
import QRCode from 'qrcode'
import { useTranslation } from 'react-i18next'
import { apiBlob, saveBlob, type Schemas } from '../../api/client'
import { Dialog } from '../../components/Dialog'

/** Ссылка стола для гостя: QR ведёт на `/t/{qrToken}` (ТЗ §3, BK-03). */
export function tableUrl(qrToken: string, origin = location.origin): string {
  return `${origin}/t/${encodeURIComponent(qrToken)}`
}

/** QR стола на клиенте (библиотека qrcode, SVG) и печать карточки через window.print(). */
export function QrDialog({ table, onClose }: { table: Schemas['Table']; onClose: () => void }) {
  const { t } = useTranslation()
  const [svg, setSvg] = useState('')
  const url = tableUrl(table.qrToken)
  useEffect(() => {
    QRCode.toString(url, { type: 'svg', margin: 1, errorCorrectionLevel: 'M' })
      .then(setSvg)
      .catch((e: unknown) => console.error('QR не построен', e))
  }, [url])
  return (
    <Dialog title={t('admin.qrTitle', { number: table.number })} onClose={onClose}>
      <div className="print-area flex flex-col items-center gap-3 text-center">
        <p className="text-4xl font-extrabold">{table.number}</p>
        {svg && <img src={`data:image/svg+xml;utf8,${encodeURIComponent(svg)}`} alt={t('admin.qrTitle', { number: table.number })} className="h-64 w-64" />}
        <p className="font-semibold">{t('admin.qrHint')}</p>
        <p className="break-all text-sm text-muted">{url}</p>
      </div>
      <div className="no-print mt-4 flex gap-2">
        <button type="button" onClick={() => window.print()} className="btn btn-primary flex-1">{t('admin.print')}</button>
        <button type="button" onClick={onClose} className="btn btn-secondary flex-1">{t('cashier.close')}</button>
      </div>
    </Dialog>
  )
}

/**
 * Все QR активных столов одним PDF (ТЗ §6.13, С9; GET /api/admin/tables/qr.pdf, 4 карточки на лист A4).
 * PDF собирает сервер; файл скачивается — открыть и распечатать.
 */
export function QrPdfButton({ hallId }: { hallId: string }) {
  const { t } = useTranslation()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const download = async () => {
    setBusy(true)
    setError('')
    try {
      saveBlob(await apiBlob('core', `/api/admin/tables/qr.pdf${hallId ? `?hallId=${hallId}` : ''}`), 'food-city-qr.pdf')
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }
  return (
    <div className="flex flex-col">
      <button type="button" onClick={() => void download()} disabled={busy} className="btn btn-secondary">{t('admin.qrPdf')}</button>
      {error && <span role="alert" className="text-sm text-st-cancel-ink">{error}</span>}
    </div>
  )
}
