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
    'nav.roadmap': 'Roadmap',
    'nav.profile': 'Profile',
    'nav.logout': 'Log out',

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

    'profile.title': 'My profile',
    'profile.email': 'Email:',
    'profile.placement': 'Placement by roadmap',
    'profile.loading': 'Loading your placements…',
    'profile.takenOn': 'Taken on {date}.',
    'profile.noPlacement': 'You have not taken the placement questionnaire yet. In less than 5 minutes, it finds your starting level and marks the courses you already master.',
    'profile.takePlacement': 'Take the placement questionnaire',
    'profile.skippedOn': 'You skipped it on {date}.',
    'profile.noQuestionnaire': 'No roadmap offers a placement questionnaire yet.',
    'profile.security': 'Security',
    'profile.password.title': 'Change my password',
    'profile.password.intro': 'Your other sessions, on every device, are closed when the password changes; this one stays open.',
    'profile.password.changed': 'Your password has been changed.',
    'profile.password.submit': 'Change my password',
    'profile.logoutAll.intro': 'Lost a device or signed in on a shared computer? Sign out everywhere: every session, on every device, is closed and you will need to log in again.',
    'profile.logoutAll.submit': 'Sign out on all devices',
    'profile.logoutAll.error': 'Could not sign you out everywhere: {message}',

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
    'duration.hours': '{hours} h',
    'duration.hoursMinutes': '{hours} h {minutes} min',
    'duration.reading': '{duration} reading',
    'duration.practice': '{duration} practice',
    'duration.exam': '{duration} exam',

    'markdown.copyCode': 'Copy',
    'markdown.copyCodeLabel': 'Copy this code to the clipboard',
    'markdown.copied': 'Copied!',
    'markdown.copyFailed': 'Copy failed',

    'course.loading': 'Loading the course…',
    'course.duration': 'Estimated duration: {duration}',
    'course.sections.one': '{count} section',
    'course.sections.other': '{count} sections',
    'course.empty': 'The content of this course is being written. Please come back soon.',
    'course.reviewPending': 'This course was checked with AI assistance; a review by a human expert is still pending. Report anything that looks wrong.',
    'course.reviewMissing': 'This version of the course has not been reviewed yet. Report anything that looks wrong.',
    'course.toc': 'Course sections',
    'course.position': 'Section {index} of {total} · {minutes} min read',
    'course.end': 'You reached the end of this course. Take a moment to recall the key takeaways before the exam.',
    'course.takeExam': 'Take the exam',
    'course.retakeExam': 'Retake the exam',
    'course.examLocked': 'The exam unlocks once every section has been read ({read}/{total} read so far).',
    'course.sectionRead': 'Read',
    'course.allTakeaways': 'All key takeaways',
    'course.reviewTakeaways': 'Review the key takeaways of every section',

    'takeaways.title': 'Key takeaways',
    'takeaways.backToCourse': 'Back to the course',
    'takeaways.loading': 'Loading the key takeaways…',
    'takeaways.heading': 'Key takeaways: {course}',
    'takeaways.intro': 'The essentials of each section on one page. Try to recall each section before reading its points, then open the section again if a point surprises you.',
    'takeaways.empty': 'The content of this course is being written: no key takeaways yet.',
    'takeaways.sectionTitle': '{index}. {title}',

    'exam.backToCourse': 'Back to the course',
    'exam.loading': 'Loading the exam…',
    'exam.noExam': 'This course has no exam yet.',
    'exam.kicker': 'Exam',
    'exam.intro.one': '{count} question · answer at least {threshold}% correctly to validate the course. Answer from memory first: recalling is what anchors knowledge.',
    'exam.intro.other': '{count} questions · answer at least {threshold}% correctly to validate the course. Answer from memory first: recalling is what anchors knowledge.',
    'exam.missedFirst': 'Questions you missed last time come first. The order of questions and answers changes at every attempt.',
    'exam.bank': 'Questions are drawn from a bank of {bank}: each attempt asks a new selection, starting with those you have not seen yet.',
    'exam.reloaded': 'This exam was reloaded in another tab or already checked, so a new set of questions was drawn. Please answer them.',
    'exam.passed': 'Passed',
    'exam.notPassed': 'Not passed yet',
    'exam.unlocked': 'Unlocked: {steps}',
    'exam.validated': 'The course is validated.',
    'exam.reviewPlanned': 'Retake this exam on {date}: spaced reviews anchor it for good.',
    'exam.tryAgainHint': 'Review the explanations below, reread the course, then try again.',
    'exam.readFirst': 'Read every section of the course before taking the exam. Still to read:',
    'exam.shortAnswerLabel': 'Type your answer (a few words)',
    'exam.trueFalseHint': 'True or false?',
    'exam.progress': 'Question {current} of {total}',
    'exam.answered': '{answered}/{total} answered',
    'exam.navLabel': 'Exam questions',
    'exam.goTo': 'Go to question {number}',
    'exam.previous': 'Previous question',
    'exam.next': 'Next question',
    'exam.yourAnswer': 'Your answer:',
    'exam.correctAnswer': 'Correct answer:',
    'exam.why': 'Why:',
    'exam.reviewSection': 'Review this in the lesson: {order}. {title}',
    'exam.statusValidated': 'Course validated',
    'exam.statusNotValidated': 'Course not validated',
    'exam.threshold': 'Pass mark: {threshold}%.',
    'exam.noMistakes': 'Every answer is correct.',
    'exam.mistakes.one': 'You missed {count} question: its correction is below.',
    'exam.mistakes.other': 'You missed {count} questions: their corrections are below.',
    'exam.reviewSectionsTitle': 'Sections of the lesson to review:',
    'exam.reviewSectionItem': '{order}. {title}',
    'exam.sectionMistakes.one': '{count} mistake',
    'exam.sectionMistakes.other': '{count} mistakes',
    'exam.correct': '✓ Correct.',
    'exam.incorrect': '✗ Incorrect.',
    'exam.answerRequired': 'Please answer every question.',
    'exam.checking': 'Checking…',
    'exam.submit': 'Submit my answers',
    'exam.retry': 'Try again',
    'exam.retryIn.one': 'You can try again in {count} minute (at {time}). Use this break to reread the course.',
    'exam.retryIn.other': 'You can try again in {count} minutes (at {time}). Use this break to reread the course.',
    'exam.cooldownTitle': 'Take a short break before your next attempt',
    'exam.cooldownReady': 'The waiting time is over: you can take the exam again.',
    'exam.start': 'Start the exam',
    'exam.historyTitle': 'Your attempts',
    'exam.attemptPassed': 'passed',
    'exam.attemptFailed': 'not passed',
    'exam.attemptScore': '{score}% ({correct}/{total})',
    'exam.attempts.one': '{count} attempt',
    'exam.attempts.other': '{count} attempts',
    'exam.attemptsSummary': '{attempts} · best {best}% · last {last}%',
    'exam.reviewDue': 'Review due now',
    'exam.nextReview': 'Next review: {date}',

    'placement.backToProfile': 'Back to my profile',
    'placement.title': 'Placement questionnaire',
    'placement.loading': 'Loading the questionnaire…',
    'placement.toRoadmap': 'Go to my roadmap',
    'placement.restart': 'Take it again',
    'placement.intro': 'Answer {count} short questions about Python, maths, machine learning, deep learning and your goal. It takes about {minutes} minutes.',
    'placement.rule': 'Score {threshold}% or more on a theme and its module is marked “Validated by placement”: you start at the right level and can still open those courses at any time. If you don\'t know an answer, choose “I don\'t know” rather than guessing.',
    'placement.start': 'Start',
    'placement.skipFromIntro': 'Skip and start with the first module',
    'placement.position': 'Question {index} of {total}',
    'placement.progress': 'Questionnaire progress',
    'placement.computing': 'Computing your level…',
    'placement.seeLevel': 'See my level',
    'placement.skip': 'Skip the questionnaire and start with the first module',

    'placementResult.kicker': 'Your starting level',
    'placementResult.startWith': 'Start with',
    'placementResult.step': 'Step {title}',
    'placementResult.allValidated': 'Every course of the roadmap is already validated.',
    'placementResult.threshold': 'A module is validated when you score {threshold}% or more on its theme.',
    'placementResult.score': '{score}% ({correct} / {total} correct answers)',
    'placementResult.courses': '{count} course(s) marked “Validated by placement” — they stay open whenever you want to review them:',
    'placementResult.noCourse': 'No course was validated by placement.',
    'placementResult.goal': 'Your goal:',
    'placementResult.mastered': 'Mastered',
    'placementResult.toLearn': 'To learn',

    'reviews.title': 'Daily review',
    'reviews.intro': 'Spaced repetition: recall the answer before turning the card, then rate how well you remembered it. Cards you know well come back less often.',
    'reviews.loading': 'Loading your flashcards…',
    'reviews.progress': 'Card {index} of {total}',
    'reviews.new': 'New',
    'reviews.showAnswer': 'Show answer',
    'reviews.rateHint': 'How well did you remember it?',
    'reviews.rating.again': 'Again',
    'reviews.rating.hard': 'Hard',
    'reviews.rating.good': 'Good',
    'reviews.rating.easy': 'Easy',
    'reviews.interval.one': 'in {count} day',
    'reviews.interval.other': 'in {count} days',
    'reviews.done.one': 'Well done: you reviewed {count} card today.',
    'reviews.done.other': 'Well done: you reviewed {count} cards today.',
    'reviews.empty': 'No card to review today: come back tomorrow.',
    'reviews.noDeck': 'Your deck is empty: validate a course to add its flashcards.',
    'reviews.backToRoadmap': 'Back to the roadmap'
  }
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
