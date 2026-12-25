import Icon from './Icon'
import MaterialDownloadButton from './MaterialDownloadButton'
import { formatBytes } from '../utils/dateTime'

export default function PortalMaterialRow({ material, onPreview, fetchDownload }) {
  return (
    <li className="portal-material-card">
      <div className="portal-material-info">
        <Icon name="file" />
        <div className="portal-material-meta">
          <strong>{material.originalName}</strong>
          <span className="empty-note">
            {formatBytes(material.sizeBytes)}
            {material.inherited ? ' · из шаблона курса' : ''}
          </span>
        </div>
      </div>
      <div className="action-group">
        {material.previewable && (
          <button type="button" className="ghost-button portal-file-action" onClick={() => onPreview(material)}>
            Открыть
          </button>
        )}
        <MaterialDownloadButton material={material} fetchDownload={fetchDownload} />
      </div>
    </li>
  )
}
