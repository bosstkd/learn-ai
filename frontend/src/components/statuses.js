// Libellés affichés pour les statuts renvoyés par l'API.
export const STATUS_LABELS = {
  LOCKED: 'Locked',
  AVAILABLE: 'Available',
  IN_PROGRESS: 'In progress',
  VALIDATED: 'Validated'
}

export function statusLabel(status) {
  return STATUS_LABELS[status] ?? status
}
