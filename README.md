# NAWODY VPN

> Client VPN Android universel, multi-protocoles, avec import de configurations personnelles et compatibilité avec des fournisseurs tiers.

**Nom :** NAWODY VPN  
**Plateforme cible :** Android  
**Langue du projet :** Français (interface et documentation initiales)  
**État global :** socle Android présent ; premier raccordement Xray/TUN ajouté ; compilation CI de cette intégration en cours ; trafic réel et test appareil encore à valider  
**Version cible actuelle :** 0.1.0 (socle de démarrage, non utilisable comme VPN de production)

---

## 1. Vision du produit

NAWODY VPN est un **client VPN Android**, pas un nouveau protocole ni nécessairement un fournisseur d'accès VPN. Il réutilise des moteurs et bibliothèques open source existants, expose une interface unifiée et permet à l'utilisateur d'importer des profils provenant de ses propres serveurs ou de fournisseurs compatibles.

Objectifs :
- Une interface sombre, claire et simple.
- Plusieurs moteurs de tunnel derrière une architecture commune.
- Import de profils par fichier, lien/URI, QR Code et abonnement.
- Gestion des profils, favoris, fournisseurs et erreurs.
- Établissement d'un vrai tunnel Android via `VpnService` et un moteur réseau opérationnel.
- Affichage honnête de l'état : importé, prêt, connexion en cours, connecté, erreur. Ne jamais afficher « connecté » sans tunnel réellement établi.

### Hors périmètre initial
- Créer un réseau mondial de serveurs VPN propriétaire.
- Garantir la compatibilité avec tous les fournisseurs ou tous les formats propriétaires.
- Promettre l'anonymat absolu ou une sécurité sans audit.
- Contourner les contrôles d'accès, les restrictions ou les conditions d'utilisation des réseaux tiers.

---

## 2. Fonctionnalités prévues

| Fonctionnalité | Description | État |
|---|---|---|
| Accueil sombre | Identité NAWODY, état, raccourcis import, familles de protocoles, profils | 🟡 Interface repensée ; validation visuelle sur appareil à faire |
| Profils | Liste et conservation locale chiffrée AES-GCM via Android Keystore | 🟡 Liste et persistance initiales ajoutées ; édition/suppression/favoris à faire |
| Import de fichiers | Sélecteur Android et détection par contenu | 🟡 Import initial ; formats SSH, stunnel, HTTP détectés de façon préliminaire |
| Import par lien | URI et collage manuel de configurations | 🟡 Collage, éditeur manuel et types de profils ajoutés |
| Import QR Code | Lecture via Google Code Scanner (Play services), extraction puis détection du profil | 🟡 Intégration compilée par CI ; test sur appareil à faire |
| Abonnements | URL HTTPS, actualisation, fusion/dédoublonnage des profils | 🔴 À faire |
| Moteur Xray | VLESS, VMess, Trojan, Shadowsocks selon prise en charge du moteur | 🟡 Adaptateur TUN et cycle de service ajoutés ; validation CI et test serveur à faire |
| Moteur SSH | Tunnel SSH via bibliothèque/moteur maintenu | 🔴 Détection/import seulement ; moteur à intégrer |
| WireGuard | Import et connexion de profils WireGuard | 🔴 À intégrer |
| OpenVPN | Import et connexion de profils OpenVPN | 🔴 À intégrer |
| Ping | Mesure réelle vers un serveur/profil, avec timeout | 🔴 À faire |
| Journaux | Événements utiles, erreurs et diagnostic sans secrets | 🔴 À faire |
| Paramètres réseau | DNS, IPv4/IPv6, MTU, routage par application | 🟡 DNS, IPv4/IPv6 et MTU configurés dans le premier moteur ; tests fuite/réseau à faire |
| Sécurité | Stockage chiffré, masquage des secrets, validation stricte | 🔴 À faire |
| Tests | Tests unitaires, appareils réels, tests de fuite et reconnexion | 🔴 À faire |

Légende : 🟢 terminé et vérifié · 🟡 partiel / présent mais non validé · 🔴 non commencé ou non opérationnel.

---

## 3. Architecture technique cible

```text
NAWODY VPN (Android / Kotlin / Jetpack Compose)
│
├── Présentation
│   ├── Accueil / état de connexion
│   ├── Profils / fournisseurs / abonnements
│   ├── Import fichier / URI / QR
│   ├── Journaux / diagnostic
│   └── Paramètres
│
├── Domaine
│   ├── Profile model + validation
│   ├── ProfileRepository
│   ├── SubscriptionManager
│   ├── ConnectionCoordinator
│   └── Ping / diagnostics
│
├── Import
│   ├── Parsers URI (VLESS, VMess, Trojan, SS, SSH…)
│   ├── Parser JSON Xray
│   ├── Parser WireGuard
│   ├── Parser OpenVPN
│   └── QR / fichier / lien d'abonnement
│
├── Moteurs (adaptateurs communs)
│   ├── Xray-core
│   ├── SSH
│   ├── WireGuard
│   └── OpenVPN
│
└── Couche Android
    ├── VpnService + permission utilisateur
    ├── Interface TUN / routage IP
    ├── DNS / IPv4 / IPv6 / MTU
    ├── Notification de premier plan
    └── Protection des sockets et arrêt propre
```

### Règle d'architecture importante

`VpnService` fournit l'interface VPN Android (TUN), mais **ne réalise pas à lui seul le tunnel vers un serveur**. Chaque moteur doit être réellement intégré et raccordé au trafic TUN, avec gestion du cycle de vie, des sockets, du routage et des erreurs. Un profil reconnu par le parseur n'est pas nécessairement valide ni connectable.

Les moteurs ne doivent pas être tous forcés dans une même implémentation technique : chaque adaptateur traduit le profil et les options vers l'API du moteur concerné. Le coordinateur choisit le moteur compatible et gère une seule session active, sauf décision explicite contraire.

---

## 4. Formats et compatibilité visés

L’interface propose maintenant les familles V2Ray/Xray, SSH, TLS/SSL (stunnel), TLS/SSL et HTTP. Le détecteur sait reconnaître certains URI et fichiers texte courants ; cela permet de classer et conserver un profil, pas de garantir qu’il soit valide ni de le connecter. L’export actuel enregistre la configuration brute d’un profil individuel.

- Xray : URI `vless://`, `vmess://`, `trojan://`, `ss://` et configurations JSON prises en charge par la version choisie.
- SSH : paramètres/profils SSH selon un format documenté ; ne pas supposer qu'un fichier arbitraire est compatible.
- WireGuard : fichier de configuration `.conf`.
- OpenVPN : profil `.ovpn`.
- Abonnements : URL HTTPS renvoyant une liste de profils dans un format pris en charge.

Chaque parseur doit avoir des tests avec exemples valides, invalides, incomplets et malveillants. Les formats doivent être identifiés par leur contenu et leur structure, pas seulement par l'extension du fichier.

---

## 5. Sécurité, confidentialité et conformité

- Demander et respecter l'autorisation Android de création de VPN.
- Ne jamais journaliser mots de passe, clés privées, tokens, UUID ou URI complètes contenant des secrets.
- Stocker les profils sensibles dans un stockage chiffré adapté.
- Valider les URI, JSON, fichiers et QR avant de les transmettre aux moteurs.
- Limiter taille, durée et fréquence des téléchargements d'abonnements ; utiliser HTTPS et gérer les redirections de façon sûre.
- Ne pas télécharger ou exécuter de code arbitraire provenant d'un profil.
- Vérifier les licences et obligations de redistribution de chaque moteur, SDK et dépendance avant publication.
- Documenter les données collectées, la politique de logs et la politique de confidentialité.
- Tester les fuites DNS/IPv6, le comportement en changement de réseau, la reconnexion, l'arrêt du service et le mode « always-on » si pris en charge.
- Ne pas promettre « no logs » sans architecture, politique et vérification qui le justifient.

---

## 6. Feuille de route et critères de validation

### Phase 0 — Dépôt et socle Android
- [x] Déposer le projet Android Gradle/Kotlin dans ce dépôt.
- [x] Vérifier la compilation Debug et les tests unitaires sur le commit de base (run `52131151360`).
- [ ] Vérifier l'installation et le lancement sur un appareil Android réel.
- [x] Mettre en place une CI GitHub Actions pour compiler le projet.
- [x] Documenter les versions Android, JDK, Gradle et dépendances.
- [x] Confirmer le build du stockage chiffré (run `52131585163`).
- [x] Confirmer le build du scan QR corrigé (run `52131707732`).
- [x] Confirmer le build avec l'AAR libXray et l'adaptateur natif (run `52132500259`, succès).

**Validation :** le dépôt contient le code source complet et le build Debug passe sur CI.

### Phase 1 — Modèle de profils et import robuste
- [x] Créer un modèle de profil initial (id, nom, protocole, source, configuration).
- [x] Première détection des URI SSH/HTTP, de configurations stunnel simples et sélection manuelle du type (validation complète à faire).
- [ ] Import fichier via Storage Access Framework.
- [x] Import URI par collage (détection préliminaire uniquement).
- [x] Intégrer le scan QR via Google Code Scanner ; la donnée scannée passe par le détecteur de format existant (validation stricte encore à faire).
- [x] Ajouter une saisie manuelle, sélection du type et export individuel de configuration.
- [ ] Ajouter aperçu avant import, validation stricte, édition/suppression et export groupé.
- [x] Ajouter une persistance locale chiffrée AES-GCM avec clé Android Keystore (validation CI en cours).
- [x] Bloquer les nouveaux imports si le déchiffrement Keystore échoue, pour éviter d'écraser les données chiffrées ; récupération/restauration à documenter.
- [x] Tests unitaires initiaux du détecteur de formats (socle CI) ; couverture protocole complète à faire.

**Validation :** les profils valides sont enregistrés et réaffichés après redémarrage ; les entrées invalides sont refusées sans crash ni fuite de secret.

### Phase 2 — Premier tunnel réel : Xray
- [x] Choisir XTLS/libXray, wrapper Android officiel de Xray-core ; tag épinglé `v1.261222.0` (Xray-core v26.12.22), licence MIT pour libXray et MPL-2.0 pour Xray-core.
- [x] Définir la génération de l'AAR Android via gomobile, Go 1.27.5 et Android NDK r30 dans CI.
- [x] Ajouter `XrayCoreBridge.kt` pour l'API native ; AAR, compilation Android et tests unitaires validés par CI (run `52132500259`).
- [x] Ajouter `XrayTunnelEngine` et le cycle de service VPN au premier raccordement (validation CI en cours).
- [x] Transmettre le FD TUN Android via `env.xray.tun.fd` dans la configuration Xray.
- [x] Ajouter DNS Go via `LibXray.setDNS`, callback `protect(fd)`, routes IPv4/IPv6 et MTU 1500.
- [ ] Valider le démarrage/arrêt propre sur appareil réel, les changements réseau et les fuites DNS/IPv6.
- [ ] Tester VLESS sur serveur autorisé et vérifier le trafic réel ; le statut notification actuel indique seulement « Tunnel Xray actif » après création TUN et état Xray démarré.
- [ ] Vérifier la connexion distante, la résolution DNS, IPv4/IPv6, la reconnexion et l'arrêt propre avant de revendiquer une connectivité complète.

**Validation :** trafic réel d'une application Android passe dans le tunnel vers un serveur de test autorisé ; déconnexion et erreurs sont propres.

**Implémentation initiale ajoutée (non encore validée sur appareil) :**
- `XrayConfigFactory.kt` construit un inbound `tun`, ajoute le FD dans le champ racine `env.xray.tun.fd` et fixe `autoOutboundsInterface` à l'interface physique détectée.
- `XrayTunnelEngine.kt` crée l'interface Android avec routes IPv4/IPv6, MTU 1500, DNS Android et protection des sockets via les signatures gomobile confirmées par `javap` : `DialerController.protectFd(long): boolean`, `LibXray.registerDialerController` et `LibXray.setDNS`.
- `NawodyVpnService` est devenu un service de premier plan de type `systemExempted`, avec notifications et actions connecter/déconnecter.
- L'écran permet de demander la permission VPN puis de démarrer Xray pour les profils supportés. Les profils WireGuard/OpenVPN/SSH restent non pris en charge par ce moteur.
- Les tests JVM du générateur de configuration ont été ajoutés ; le build de ces changements doit encore passer en CI. Aucun test de trafic réel n'a encore été réalisé.

### Phase 3 — Autres moteurs
- [ ] WireGuard : intégration officielle/maintenue, import .conf, tests.
- [ ] OpenVPN : intégration d'un moteur Android maintenu, import .ovpn, tests.
- [ ] SSH : sélectionner une bibliothèque maintenue, définir les formats et raccorder le trafic.
- [ ] Contrat commun d'adaptateur et tests de conformité pour chaque moteur.

**Validation :** chaque moteur est testé indépendamment avec un serveur de test contrôlé.

### Phase 4 — Abonnements et fournisseurs
- [ ] Ajouter et supprimer une URL d'abonnement HTTPS.
- [ ] Actualisation manuelle puis planifiée.
- [ ] Parser uniquement les formats supportés.
- [ ] Dédoublonner et préserver les profils modifiés localement.
- [ ] Afficher date de mise à jour et erreurs.
- [ ] Ne pas exposer les URL contenant des tokens dans les logs.

**Validation :** un abonnement de test actualise correctement les profils sans perdre les favoris ni divulguer de secrets.

### Phase 5 — Qualité d'utilisation
- [ ] Ping réel avec timeout et distinction entre ping ICMP indisponible et test TCP.
- [ ] Journaux structurés, filtrables et expurgés des secrets.
- [ ] Favoris, recherche, tri et filtres.
- [ ] DNS personnalisé et routage par application si compatible.
- [ ] Gestion de reconnexion et changements Wi-Fi/mobile.
- [ ] Accessibilité, traductions et états de chargement.

### Phase 6 — Sécurité et publication
- [ ] Revue de sécurité du cycle TUN et des parsers.
- [ ] Tests de fuite DNS, IPv6 et trafic hors tunnel.
- [ ] Tests batterie, stabilité, réseau instable et appareils réels.
- [ ] Vérification licences, notices open source et attribution.
- [ ] Politique de confidentialité et fiche Google Play.
- [ ] Signature, versionnement et procédure de release.

---

## 7. Méthode de travail : suivi à chaque itération

À chaque étape de développement, le suivi doit être mis à jour dans ce README :

1. Lire l'état réel du dépôt et les fichiers concernés.
2. Comparer le code aux tâches et critères de validation ci-dessus.
3. Exécuter ou examiner les tests/build disponibles ; ne pas déclarer un test réussi sans résultat.
4. Corriger les erreurs constatées avant d'ajouter la prochaine fonctionnalité.
5. Mettre à jour les cases et la section « Journal des changements » avec des preuves (fichiers, tests, commit/PR).
6. Indiquer clairement les blocages et la prochaine tâche unique.

**Important :** ce suivi se fait à chaque reprise de travail ou demande de progression. Il n'y a pas de surveillance automatique du dépôt entre les sessions ; une automatisation CI peut toutefois vérifier compilation et tests à chaque push.

---

## 8. État du dépôt vérifié

- [x] Dépôt GitHub `uflteka3/NAWODY-VPN` repéré.
- [x] Projet Android initial présent (`app/`, Gradle, Kotlin, Jetpack Compose).
- [x] CI GitHub Actions configurée ; premier build Debug et tests unitaires réussis (run `52131151360`).
- [x] Build et tests unitaires du stockage chiffré et du scan QR validés sur le commit `2f8040f`.
- [x] Valider le pipeline de compilation de libXray et l'assemblage AAR (run `52132500259`, commit `2bf1a64`).
- [x] Ajouter un adaptateur Kotlin minimal vers l'API native libXray (`convertShareLinksToXrayJson`, `testXray`, `runXray`, `stopXray`, état/version).
- [ ] Installation sur appareil Android réel à vérifier.
- [x] libXray est compilé depuis le tag amont épinglé et le pont Kotlin compile (run `52132500259`).
- [ ] Création TUN, protection des sockets, DNS et connexion réelle ne sont pas encore raccordés.
- [x] Documenter le contrat amont TUN Android vérifié dans `docs/xray-android-tun.md`.
- [x] Ajouter la publication de l'APK Debug comme artefact GitHub Actions (à confirmer sur le prochain run).

---

## 9. Journal des changements

### 2026-12-27 — Socle Android et persistance initiale
- Ajout du projet Android Kotlin/Compose, du service VPN déclaré et du workflow CI.
- Premier run CI : compilation Debug et tests unitaires réussis (run `52131151360`, commit `941683612625afcd2bd7bf6c2e2e258eada991c2`).
- Ajout de `ProfileStore.kt` : stockage local chiffré AES-GCM, clé conservée dans Android Keystore.
- Ajout du scan QR via Google Code Scanner (`play-services-code-scanner:16.1.0`) ; build CI réussi sur le commit `2f8040f`, test sur appareil à faire.
- CI étendue pour construire l'AAR Android depuis le tag amont libXray `v1.261222.0` avec Go 1.27.5 et NDK r30 ; AAR, compilation Android et tests unitaires confirmés en succès (run `52132500259`, commit `2bf1a64`).
- Ajout de `XrayCoreBridge.kt`, adaptateur natif pour conversion des liens, validation de configuration, démarrage/arrêt et lecture de l'état/version. Compilation vérifiée par CI ; cet adaptateur n'établit pas à lui seul un tunnel VPN.
- Vérification du contrat amont libXray : API `Invoke` version 3 ; `RegisterDialerController`, `RegisterListenerController` et `SetDNS` sont exposés par l'enveloppe Android ; le FD TUN doit être transmis dans l'objet racine `env` de la configuration Xray sous `xray.tun.fd` (l'ancienne API `SetTunFd` est supprimée). Xray duplique le FD et l'application conserve le descripteur original.
- Ajout de `docs/xray-android-tun.md` : cycle de vie cible et points restant à valider avant d'écrire le service.
- Ajout d'un upload d'APK Debug dans GitHub Actions (rétention 7 jours), sous réserve de validation du run déclenché par ce changement.
- Durcissement du chargement des profils : si le déchiffrement échoue, l'application bloque les nouveaux imports pour éviter d'écraser les données chiffrées existantes.
- Mise à jour de `MainActivity.kt` pour charger et enregistrer les profils importés.
- Validation du dernier commit en attente dans GitHub Actions ; scan QR et moteurs restent à faire.

### 2026-12-27 — Initialisation du cahier des charges
- Création du README de référence.
- Définition du périmètre : client Android universel, multi-moteurs.
- Ajout des fonctionnalités, architecture, exigences de sécurité et phases.
- État : documentation initiale créée ; aucun moteur VPN opérationnel vérifié.
- Prochaine action : ajouter le projet Android au dépôt et mettre en place la compilation CI.

---

## 10. API comptes et synchronisation (backend)

- [x] API Node avec endpoints d'inscription, connexion, renouvellement/révocation de session et compte courant.
- [x] Hash des mots de passe scrypt ; access tokens courts ; refresh tokens stockés hachés et rotatifs.
- [x] API de synchronisation des profils sous forme d'enveloppes chiffrées AES-256-GCM ; aucune configuration VPN en clair côté serveur.
- [x] Base PostgreSQL Free créée sur Render (`nawody-db`, Francfort, PostgreSQL 18) ; statut `available` au 2026-12-27.
- [ ] Renseigner `DATABASE_URL` (Internal Database URL) dans l'environnement du service Render et `JWT_SECRET` (secret aléatoire) avant d'activer les routes de comptes.
- [ ] Développer côté Android le chiffrement de bout en bout et une stratégie de récupération/partage de clé entre appareils.
- [ ] Vérification e-mail, récupération de mot de passe, MFA, rate limiting partagé, sauvegardes et tests de sécurité avant production.

Documentation : [`docs/api-auth-and-sync.md`](docs/api-auth-and-sync.md).

**Important :** le Keystore Android est local à un appareil ; il ne suffit pas pour déchiffrer des profils synchronisés sur un second appareil. Ne jamais envoyer de profils en clair à l'API.

---

## 11. Informations du dépôt

- Dépôt : [uflteka3/NAWODY-VPN](https://github.com/uflteka3/NAWODY-VPN)
- Branche de travail initiale : `main`
- Fichier de pilotage : `README.md`
