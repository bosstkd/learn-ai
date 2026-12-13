// Story #131 : édition BILINGUE des questions d'examen et de rappel (format des fichiers d'examen + variante `fr`
// {prompt, options[{id,label}], explanation, acceptedAnswers}), calculs purs. Identifiants, type, bonne réponse,
// section et identifiants des options sont UNIQUES (communs aux deux langues) ; seuls les textes ont une variante.

const TEXT_FIELDS = ['prompt', 'explanation']

function clone(questions) {
  return JSON.parse(JSON.stringify(questions || []))
}

function blankToNull(value) {
  return typeof value === 'string' && value.trim() ? value : null
}

/**
 * Questions lisibles dans le texte JSON `draft` (liste d'objets), sinon `null` (JSON en cours de saisie ou invalide :
 * seul l'éditeur JSON est montré).
 */
export function parsedQuestions(draft) {
  try {
    const value = JSON.parse(draft)
    return Array.isArray(value) && value.every((q) => q && typeof q === 'object' && !Array.isArray(q)) ? value : null
  } catch {
    return null
  }
}

/** Type d'une question (absent = CHOICE). */
export function questionType(question) {
  return question?.type || 'CHOICE'
}

/** Texte `field` (prompt | explanation) dans la langue `lang` ('' si absent). */
export function questionText(question, field, lang) {
  const value = lang === 'fr' ? question?.fr?.[field] : question?.[field]
  return value || ''
}

/** Libellé de l'option `optionId` dans la langue `lang`. */
export function optionLabel(question, optionId, lang) {
  const options = lang === 'fr' ? question?.fr?.options : question?.options
  return (options || []).find((o) => o.id === optionId)?.label || ''
}

/** Réponses acceptées dans la langue `lang`, une par ligne. */
export function acceptedAnswersText(question, lang) {
  const list = lang === 'fr' ? question?.fr?.acceptedAnswers : question?.acceptedAnswers
  return (list || []).join('\n')
}

/** Variante française normalisée (objet complet, options alignées sur les identifiants anglais). */
function frenchOf(question) {
  const fr = question.fr || {}
  const options = questionType(question) === 'CHOICE'
    ? (question.options || []).map((o) => ({ id: o.id, label: (fr.options || []).find((f) => f.id === o.id)?.label || '' }))
    : []
  return {
    prompt: fr.prompt ?? null,
    options,
    explanation: fr.explanation ?? null,
    acceptedAnswers: fr.acceptedAnswers || []
  }
}

/** Variante vide => retirée (`fr` absent), comme une question saisie sans traduction. */
function tidy(question) {
  const fr = question.fr
  if (fr && !blankToNull(fr.prompt) && !blankToNull(fr.explanation) && !(fr.acceptedAnswers || []).length
    && (fr.options || []).every((o) => !blankToNull(o.label))) {
    delete question.fr
  }
  return question
}

/** Questions avec le texte `field` de la question `index` remplacé dans la langue `lang`. */
export function withText(questions, index, field, lang, value) {
  if (!TEXT_FIELDS.includes(field)) throw new Error(`Not a text field: ${field}`)
  const next = clone(questions)
  const q = next[index]
  if (lang === 'fr') {
    q.fr = frenchOf(q)
    q.fr[field] = value
  } else {
    q[field] = value
  }
  next[index] = tidy(q)
  return next
}

/** Questions avec le libellé de l'option `optionId` de la question `index` remplacé dans la langue `lang`. */
export function withOptionLabel(questions, index, optionId, lang, value) {
  const next = clone(questions)
  const q = next[index]
  if (lang === 'fr') {
    q.fr = frenchOf(q)
    q.fr.options = q.fr.options.map((o) => (o.id === optionId ? { ...o, label: value } : o))
  } else {
    q.options = (q.options || []).map((o) => (o.id === optionId ? { ...o, label: value } : o))
  }
  next[index] = tidy(q)
  return next
}

/** Questions avec les réponses acceptées (une par ligne) de la question `index` remplacées dans la langue `lang`. */
export function withAcceptedAnswers(questions, index, lang, text) {
  const list = String(text || '').split('\n').map((line) => line.trim()).filter(Boolean)
  const next = clone(questions)
  const q = next[index]
  if (lang === 'fr') {
    q.fr = frenchOf(q)
    q.fr.acceptedAnswers = list
  } else {
    q.acceptedAnswers = list
  }
  next[index] = tidy(q)
  return next
}

/**
 * Questions avec le champ COMMUN `name` (id, correctOptionId, section) de la question `index` remplacé : saisi une
 * seule fois, il vaut pour les deux langues.
 */
export function withCommonField(questions, index, name, value) {
  if (!['id', 'correctOptionId', 'section'].includes(name)) throw new Error(`Not a common field: ${name}`)
  const next = clone(questions)
  const parsed = name === 'section' ? (value === '' || value === null ? undefined : Number(value)) : value
  if (parsed === undefined) delete next[index][name]
  else next[index][name] = parsed
  return next
}

/** Nombre de textes français absents (anglais présent, français vide) dans ces questions. */
export function missingFrenchCount(questions) {
  let missing = 0
  for (const q of questions || []) {
    for (const field of TEXT_FIELDS) {
      if (blankToNull(q[field]) && !blankToNull(q.fr?.[field])) missing++
    }
    if (questionType(q) === 'CHOICE') {
      for (const o of q.options || []) {
        if (blankToNull(o.label) && !blankToNull(optionLabel(q, o.id, 'fr'))) missing++
      }
    }
    if (questionType(q) === 'SHORT_ANSWER' && !(q.fr?.acceptedAnswers || []).length) missing++
  }
  return missing
}
