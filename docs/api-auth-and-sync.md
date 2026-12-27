# API NAWODY — comptes et synchronisation

## Configuration Render

Le service web `nawody-api-f3me` doit avoir ces variables dans **Environment** :

- `DATABASE_URL` : Internal Database URL de la base Render `nawody-db` (ne jamais utiliser l'External Database URL pour le service situé dans la même région).
- `JWT_SECRET` : secret aléatoire d'au moins 32 octets. Ne pas le committer ni le communiquer dans le chat.

Le serveur démarre même si la base n'est pas encore reliée : `GET /health` renvoie alors `database: false`, et les routes de comptes répondent `503`. Après configuration, le schéma est créé automatiquement au démarrage. Les tables sont préfixées `nawody_`.

## Authentification

Toutes les routes utilisent HTTPS. Les mots de passe sont stockés sous forme de hash scrypt (jamais en clair). Les tokens d'accès HS256 expirent après 15 minutes. Les refresh tokens aléatoires sont stockés uniquement sous forme de hash SHA-256 et renouvelés à chaque utilisation.

- `POST /api/v1/auth/register` — JSON `{ "email": "...", "password": "..." }`; mot de passe de 10 à 128 caractères.
- `POST /api/v1/auth/login` — mêmes champs ; retourne `user`, `accessToken`, `expiresIn`, `refreshToken`.
- `POST /api/v1/auth/refresh` — JSON `{ "refreshToken": "..." }`; rotation du refresh token.
- `POST /api/v1/auth/logout` — révoque le refresh token fourni.
- `GET /api/v1/me` — en-tête `Authorization: Bearer <accessToken>`.

## Profils synchronisés

Le serveur ne doit jamais recevoir une configuration VPN en clair. Le client doit chiffrer le profil complet avant l'envoi avec AES-256-GCM. Le serveur valide l'enveloppe, la stocke comme JSON opaque et ne possède pas la clé de déchiffrement.

- `GET /api/v1/profiles` — liste des enveloppes chiffrées de l'utilisateur.
- `PUT /api/v1/profiles/{uuid}` — JSON `{ "encryptedProfile": { "version": 1, "algorithm": "AES-256-GCM", "nonce": "<base64url 12 octets>", "ciphertext": "<base64url ciphertext + tag>" } }`.
- `DELETE /api/v1/profiles/{uuid}` — supprime uniquement un profil appartenant au compte authentifié.

Limite actuelle : 128 profils par compte, taille maximale du ciphertext 512 Kio. Les identifiants de profil ne donnent jamais accès aux données d'un autre compte.

## Limites à traiter avant une mise en production

- Pas encore de vérification d'adresse e-mail, de récupération/réinitialisation de mot de passe ni de MFA.
- Le rate limiting actuel est en mémoire du processus ; il doit être partagé et durci avant montée en charge.
- La stratégie de clé de chiffrement multi-appareils doit être conçue côté Android (phrase secrète/recovery key ou autre mécanisme explicite). La clé Android Keystore locale seule ne peut pas déchiffrer sur un autre appareil.
- Prévoir sauvegardes, politique de rétention, surveillance et tests de restauration.
- Le service API ne relaie aucun trafic VPN et n'est pas un serveur VPN.
- L'offre PostgreSQL Free Render est temporaire (expiration affichée dans le Dashboard) ; planifier une migration/sauvegarde avant échéance.
