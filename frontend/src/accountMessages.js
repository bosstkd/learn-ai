// Textes du questionnaire de positionnement et du profil (pages chargées à la demande) : ajoutés au catalogue à
// l'import, ils restent hors du bundle d'entrée (story #114). Mêmes règles que src/i18n.js.
import { addMessages } from './i18n'

export const accountMessages = {
  en: {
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
  }
}

addMessages('en', accountMessages.en)
