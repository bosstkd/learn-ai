// Chargé avant chaque fichier de test (vite.config.js) : cookie CSRF présent, comme dans le navigateur après
// la première réponse de l'API. Les tests du jeton CSRF eux-mêmes l'effacent (tests/csrf.test.js).
document.cookie = 'XSRF-TOKEN=test-csrf-token; path=/'
