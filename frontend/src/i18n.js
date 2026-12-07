// Textes de l'interface (i18n minimal, sans dépendance). L'interface est en anglais, comme les cours.
// TOUT texte visible de l'interface passe par t(clé, params) (ou tn pour un pluriel) et vit dans un catalogue
// par langue : textes des gabarits .vue (nœuds texte et attributs placeholder/title/aria-label/alt/label),
// chaînes affichées depuis les <script setup>, libellés de components/statuses.js, messages d'erreur produits
// par le client. Seules les données venues de l'API (cours, examens, questionnaires, messages d'erreur du
// serveur) ne passent pas par le catalogue.
// Clés hiérarchiques par écran (`login.submit`, `profile.title`…), `common.*` pour les textes partagés ;
// les valeurs sont des paramètres `{nom}`. Pluriel : deux clés `<clé>.one` / `<clé>.other`, choisies par tn().
// Toujours des clés littérales (`t('x.y')`) : tests/i18n.test.js vérifie que chaque clé utilisée existe, qu'aucune
// clé n'est inutilisée et qu'aucun gabarit ne contient de texte en dur.
// Ajouter une langue = ajouter un catalogue avec exactement les mêmes clés (vérifié par tests/i18n.test.js).

export const DEFAULT_LOCALE = 'en'

export const messages = {
  en: {
    'app.brand': 'Learn AI',
    'nav.dashboard': 'Dashboard',
    'nav.roadmap': 'Roadmap',
    'nav.profile': 'Profile',
    'nav.logout': 'Log out',
    'nav.admin': 'Admin',

    'dashboard.title': 'Your progress',
    'dashboard.loading': 'Loading your dashboard…',
    'dashboard.roadmap': 'Roadmap: {title}',
    'dashboard.openRoadmap': 'Open the roadmap',
    'dashboard.courses.title': 'Courses validated',
    'dashboard.courses.count': '{validated} / {total}',
    'dashboard.courses.percent': '{percent}% of the roadmap',
    'dashboard.exams.title': 'Average exam score',
    'dashboard.exams.none': 'No exam taken yet.',
    'dashboard.exams.attempts.one': '{count} attempt, {passed} passed',
    'dashboard.exams.attempts.other': '{count} attempts, {passed} passed',
    'dashboard.exams.best': 'Average of your best scores: {score}%',
    'dashboard.streak.title': 'Learning streak',
    'dashboard.streak.days.one': '{count} day',
    'dashboard.streak.days.other': '{count} days',
    'dashboard.streak.longest': 'Longest streak: {days}',
    'dashboard.streak.doneToday': 'You have learnt today. Well done!',
    'dashboard.streak.keepGoing': 'Learn something today to keep your streak going.',
    'dashboard.streak.start': 'Read a section, take an exam or review cards to start a streak.',
    'dashboard.streak.week': 'Last 7 days',
    'dashboard.streak.active': 'active',
    'dashboard.streak.inactive': 'no activity',
    'dashboard.streak.rebuilt': 'Your activity up to {date} was rebuilt from incomplete records: some earlier days may be missing.',
    'dashboard.flashcards.title': 'Cards to review',
    'dashboard.flashcards.due.one': '{count} card due today',
    'dashboard.flashcards.due.other': '{count} cards due today',
    'dashboard.flashcards.start': 'Start reviewing',
    'dashboard.examReviews.one': '{count} exam is due for review on the roadmap.',
    'dashboard.examReviews.other': '{count} exams are due for review on the roadmap.',

    'common.email': 'Email',
    'common.password': 'Password',
    'common.currentPassword': 'Current password',
    'common.newPassword': 'New password',
    'common.confirmNewPassword': 'Confirm the new password',
    'common.passwordHint': 'At least {min} characters, including a letter and a digit.',
    'common.saving': 'Saving…',
    'common.retry': 'Retry',
    'common.previous': 'Previous',
    'common.next': 'Next',
    'common.backToLogin': 'Back to log in',
    'common.backToRoadmap': 'Back to the roadmap',
    'common.validateFirst': 'Validate these courses first:',
    'common.retakePlacement': 'Retake the placement questionnaire',

    'api.unreachable': 'Unable to reach the server. Please try again later.',
    'api.unexpected': 'An unexpected error occurred. Please try again.',

    'validation.emailRequired': 'Email is required.',
    'validation.emailInvalid': 'Please enter a valid email address.',
    'validation.passwordRequired': 'Password is required.',
    'validation.passwordTooLong': 'Password must not exceed {max} characters.',
    'validation.passwordRule': 'Password must contain at least {min} characters, including a letter and a digit.',
    'validation.currentPasswordRequired': 'Current password is required.',
    'validation.passwordsDiffer': 'The two passwords do not match.',
    'validation.passwordUnchanged': 'The new password must be different from the current one.',

    'login.title': 'Log in',
    'login.intro': 'Continue your AI engineer roadmap.',
    'login.submitting': 'Logging in…',
    'login.submit': 'Log in',
    'login.newHere': 'New here?',
    'login.toRegister': 'Create an account',
    'login.forgotPassword': 'Forgot your password?',

    'forgotPassword.title': 'Forgot your password?',
    'forgotPassword.intro': 'Enter the email address of your account: we will send you a link to choose a new password.',
    'forgotPassword.submit': 'Send me a link',
    'forgotPassword.submitting': 'Sending…',
    'forgotPassword.sent': 'If an account exists for {email}, a link to choose a new password is on its way.',
    'forgotPassword.sentHint': 'The link can be used once and expires in 1 hour. Check your spam folder if it does not arrive.',
    'forgotPassword.enterCode': 'The link does not open? Enter the code from the email',

    'resetPassword.title': 'Choose a new password',
    'resetPassword.intro': 'Once your password is changed, every session on your other devices is closed.',
    'resetPassword.submit': 'Save my new password',
    'resetPassword.codeIntro': 'Link not working? Paste the code from the email below.',
    'resetPassword.code': 'Code from the email',
    'resetPassword.codeRequired': 'Please paste the code from the email.',
    'resetPassword.requestNew': 'Request a new link',

    'register.title': 'Create your account',
    'register.intro': 'Save your progress on the AI engineer roadmap.',
    'register.checkInbox': 'Check your inbox',
    'register.emailSentBefore': 'We sent an email to',
    'register.emailSentAfter': '. It can take a few minutes to arrive. Click the confirmation link to activate your account — you can log in once your email is confirmed.',
    'register.existingAccountHint': 'If this address already has an account, the email explains how to sign in instead.',
    'register.emailNotSentBefore': 'We could not send the email to',
    'register.emailNotSentAfter': '. Please try again.',
    'register.goToLogin': 'Go to log in',
    'register.enterCode': 'The link does not open? Enter the code from the email',
    'register.submitting': 'Creating account…',
    'register.submit': 'Create account',
    'register.haveAccount': 'Already have an account?',
    'register.toLogin': 'Log in',

    'verify.title': 'Email confirmation',
    'verify.pending': 'Confirming your email address…',
    'verify.resendIntro': 'Enter your email to receive a new confirmation link.',
    'verify.codeIntro': 'Link not working? Paste the code from the email to confirm your address.',
    'verify.code': 'Code from the email',
    'verify.codeSubmit': 'Confirm my email',
    'verify.codeRequired': 'Please paste the code from the email.',

    'resend.done': 'If this account still needs to be confirmed, a new link is on its way. Check your inbox (and your spam folder).',
    'resend.sending': 'Sending…',
    'resend.submit': 'Resend the confirmation email',

    'changePassword.title': 'Choose a new password',
    'changePassword.reason': 'Our password rules have changed: passwords now need at least {min} characters, including a letter and a digit. Please choose a new password to continue.',
    'changePassword.submit': 'Save and continue',

    'roadmap.defaultHeading': 'Your AI engineer roadmap',
    'roadmap.picker': 'Roadmap',
    'roadmap.loading': 'Loading your roadmap…',
    'roadmap.overallProgress': 'Overall progress',
    'roadmap.progressCount': '{validated} of {total} courses validated',
    'roadmap.startingLevel': 'Starting level:',
    'roadmap.retakeFromProfile': 'Retake the placement questionnaire from your profile',
    'roadmap.invite.before': 'Already know some of this?',
    'roadmap.invite.link': 'Take the 5-minute placement questionnaire',
    'roadmap.invite.after': 'to start at the right level.',
    'roadmap.flashcards.title': 'Flashcards',
    'roadmap.flashcards.due.one': '{count} card to review today',
    'roadmap.flashcards.due.other': '{count} cards to review today',
    'roadmap.flashcards.start': 'Start today\'s review',
    'roadmap.flashcards.none': 'All caught up: come back tomorrow.',
    'roadmap.resume.title': 'Pick up where you left off',
    'roadmap.resume.section': 'Section {section} of {total}',
    'roadmap.resume.sectionOnly': 'Section {section}',
    'roadmap.resume.continue': 'Continue',
    'roadmap.reviews.title': 'Time to review',
    'roadmap.reviews.intro': 'Spaced repetition: retake these exams now to anchor what you learned.',
    'roadmap.reviews.detail': 'last score {score}%, due since {date}',

    'step.title': 'Step {order} · {title}',
    'step.requires': 'Requires:',
    'step.hidePrerequisites': 'Hide prerequisites',
    'step.whyLocked': 'Why is this step locked?',
    'step.missingPrerequisites': 'Missing prerequisites',
    'step.prerequisitesIntro': 'Validate the exams of these courses to unlock this step:',
    'step.emptyPrerequisite': 'This step cannot be validated until a course is added to it.',
    'step.prerequisiteStep': 'Step · {title}',
    'step.prerequisitesEmpty': 'Validate every course of the required steps.',
    'step.progress': '{validated} / {total} courses validated',
    'step.duration': 'Estimated duration: {duration}',
    'step.durationLeft': '{duration} left',
    'step.durationWithDetail': 'Estimated duration: {duration} ({detail})',
    'step.sectionsRead': '{read}/{total} sections read',
    'step.continue': 'Continue',
    'step.continueLabel': 'Continue {title} at section {section}',
    'step.empty': 'No course in this step yet: it cannot be validated, and the steps that require it stay locked.',

    'status.locked': 'Locked',
    'status.available': 'Available',
    'status.inProgress': 'In progress',
    'status.validated': 'Validated',
    'status.validatedByPlacement': 'Validated by placement',
    'prerequisite.emptyStep': '{step} has no course yet',

    'duration.minutes': '{minutes} min',
    'duration.seconds.one': '{count} second',
    'duration.seconds.other': '{count} seconds',
    'duration.minutesLong.one': '{count} minute',
    'duration.minutesLong.other': '{count} minutes',
    'duration.hours': '{hours} h',
    'duration.hoursMinutes': '{hours} h {minutes} min',
    'duration.reading': '{duration} reading',
    'duration.practice': '{duration} practice',
    'duration.exam': '{duration} exam',

  }
}

/**
 * Ajoute au catalogue d'une langue les textes d'un écran chargé à la demande (ex. src/adminContentMessages.js) :
 * ils restent hors du bundle d'entrée. Mêmes règles que le reste du catalogue (vérifiées par tests/i18n.test.js).
 */
export function addMessages(lang, catalog) {
  messages[lang] = { ...(messages[lang] || {}), ...catalog }
}

let locale = DEFAULT_LOCALE

/** Langue active ; une langue sans catalogue est ignorée. */
export function setLocale(next) {
  if (messages[next]) locale = next
  return locale
}

export function currentLocale() {
  return locale
}

/** Texte de la clé dans la langue active (repli : anglais) ; {nom} est remplacé par params.nom. */
export function t(key, params = {}) {
  const template = messages[locale]?.[key] ?? messages[DEFAULT_LOCALE][key]
  if (template === undefined) throw new Error(`Missing translation: ${key}`)
  return template.replace(/\{(\w+)\}/g, (match, name) => (name in params ? String(params[name]) : match))
}

/**
 * Texte au pluriel : clé `<key>.one` si count vaut 1, sinon `<key>.other` ; {count} vaut count.
 * Ex. tn('course.sections', 3) -> « 3 sections ». Une langue aux règles plus riches ajoutera ses formes ici.
 */
export function tn(key, count, params = {}) {
  return t(`${key}.${count === 1 ? 'one' : 'other'}`, { ...params, count })
}
