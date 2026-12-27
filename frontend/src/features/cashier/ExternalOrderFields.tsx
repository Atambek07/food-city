import { useTranslation } from 'react-i18next'
import type { OrderSchemas } from '../../api/client'

type Source = OrderSchemas['ExternalOrderRequest']['source']

export function ExternalOrderFields({ source, onSource, reference, onReference }: {
  source: Source
  onSource: (value: Source) => void
  reference: string
  onReference: (value: string) => void
}) {
  const { t } = useTranslation()
  return (
    <>
      <label className="font-medium">{t('externalOrder.source')}
        <select className="field mt-1 min-h-12" value={source} onChange={(e) => onSource(e.target.value as Source)}>
          <option value="GLOVO">Glovo</option>
          <option value="YANDEX">{t('orderSource.YANDEX')}</option>
        </select>
      </label>
      <label className="font-medium">{t('externalOrder.ref')}
        <input className="field mt-1 min-h-12" required pattern=".*\S.*" maxLength={64}
          value={reference} onChange={(e) => onReference(e.target.value)} />
      </label>
    </>
  )
}
