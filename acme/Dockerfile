# Service « acme » (profil compose acme, recette avec un nom de domaine public) : obtient puis renouvelle
# automatiquement un certificat Let's Encrypt (défi HTTP-01 servi par Nginx) et le copie dans le volume
# web-certs ; le service web le détecte et se recharge (learnai-cert-watch.sh).
FROM certbot/certbot:v5.10.0
COPY --chmod=755 learnai-acme.sh learnai-acme-deploy-hook.sh /usr/local/bin/
ENTRYPOINT ["/usr/local/bin/learnai-acme.sh"]
