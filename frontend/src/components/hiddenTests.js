// Story #249 : calculs PURS de la saisie des tests cachés d'un exercice (administration, hors bundle d'entrée).

/** Test caché vierge à compléter. */
export function emptyHiddenTest() {
  return { name: '', labelEn: '', labelFr: '', code: 'def test_():\n    assert \n' }
}

/** Copie de la liste avec le test `index` déplacé de `delta` (-1 = vers le haut) ; hors bornes = inchangée. */
export function moveHiddenTest(tests, index, delta) {
  const target = index + delta
  if (index < 0 || index >= tests.length || target < 0 || target >= tests.length) return [...tests]
  const next = [...tests]
  const [moved] = next.splice(index, 1)
  next.splice(target, 0, moved)
  return next
}

/** Copie de la liste sans le test `index`. */
export function removeHiddenTest(tests, index) {
  return tests.filter((_, i) => i !== index)
}

/** Copie de la liste avec le champ `field` du test `index` remplacé. */
export function withHiddenTestField(tests, index, field, value) {
  return tests.map((test, i) => (i === index ? { ...test, [field]: value } : test))
}

/** Corps de l'enregistrement : liste complète dans l'ordre affiché ; libellé français vide = absent (repli anglais). */
export function hiddenTestsRequest(fingerprint, tests) {
  return {
    fingerprint,
    hiddenTests: tests.map((test) => ({
      name: test.name ?? '',
      labelEn: test.labelEn ?? '',
      labelFr: test.labelFr?.trim() ? test.labelFr : null,
      code: test.code ?? ''
    }))
  }
}

/** Tests caché reçus du serveur => lignes éditables (libellé français absent = ''). */
export function editableHiddenTests(tests) {
  return (tests || []).map((test) => ({
    name: test.name ?? '', labelEn: test.labelEn ?? '', labelFr: test.labelFr ?? '', code: test.code ?? ''
  }))
}

/** Nombre de tests dont le libellé anglais est saisi mais pas le français (l'anglais sera montré). */
export function missingFrenchLabels(tests) {
  return tests.filter((test) => test.labelEn?.trim() && !test.labelFr?.trim()).length
}

/** Erreur du serveur pour le champ `field` du test `index` (clé `hiddenTests[i].champ`), '' sinon. */
export function hiddenTestError(fieldErrors, index, field) {
  return fieldErrors?.[`hiddenTests[${index}].${field}`] || ''
}
