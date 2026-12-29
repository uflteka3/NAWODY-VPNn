# Formats de configuration et état des moteurs

Cette page sépare la détection/import de la connexion réelle. NAWODY ne doit jamais proposer « Connecter » pour un format dont le moteur n'est pas branché et testé.

| Famille | Détection initiale | Moteur Android | État |
|---|---|---|---|
| V2Ray/Xray | VLESS, VMess, Trojan, Shadowsocks, JSON Xray | libXray + Android TUN | Premier adaptateur présent ; trafic réel non validé |
| SSH (direct, TLS/SNI, proxy, payload) | URI ssh:// ou formulaire | JSch + SOCKS local + Android TUN (TCP et DNS) | Présent ; trafic réel non validé |
| TLS/SSL (stunnel) | Fichier de type stunnel client avec accept/connect et options TLS | À intégrer (stunnel/OpenSSL) | Import seulement |
| TLS/SSL | URI HTTPS sélectionnée manuellement ou champ de configuration | À définir selon le protocole de transport attendu | Import seulement |
| HTTP | URI http:// et formats proxy textuels simples | À intégrer (HTTP proxy / CONNECT) | Import seulement |
| WireGuard | Fichier contenant [Interface] et PrivateKey | À intégrer | Détection historique seulement |
| OpenVPN | Profil .ovpn / directives usuelles | À intégrer | Détection historique seulement |

## Distinctions techniques importantes

- TLS/SSL n'est pas un protocole de tunnel VPN unique. TLS protège une connexion applicative ; pour transporter un tunnel, il faut définir le protocole applicatif et le moteur qui l'encapsule.
- stunnel établit une liaison TLS entre un point local et un service distant. En mode client, le fichier définit notamment client = yes, accept et connect, et peut vérifier la chaîne et le nom du certificat. Un tel profil n'est pas automatiquement un VPN IP complet.
- HTTP proxy n'est pas en soi un VPN. HTTP CONNECT demande au proxy de créer un tunnel TCP vers un hôte/port ; il ne transporte pas automatiquement tous les paquets IP Android.
- SSH utilise des directives de configuration comme Host, HostName, User et Port, ou une URI ssh://. Il faut un client SSH et une stratégie de forwarding/TUN pour en faire un tunnel VPN système.
- V2Ray/Xray utilise des formats de partage et des configurations JSON spécifiques au moteur ; la détection ne remplace pas la validation par libXray.

## Références techniques

- stunnel FAQ et exemples de mode client : https://www.stunnel.org/faq.html
- stunnel HOWTO : https://www.stunnel.org/?page=howto
- OpenSSH ssh_config : https://github.com/openssh/openssh-portable/blob/master/ssh_config.5
- HTTP CONNECT, RFC 9110 §9.3.6 : https://www.rfc-editor.org/rfc/rfc9110.html#section-9.3.6

## Prochaines étapes

1. Finaliser les parseurs structurés avec validations et tests d'exemples.
2. Choisir et intégrer un moteur SSH, puis raccorder son forwarding au TUN.
3. Définir les cas d'usage exacts de TLS simple, stunnel et HTTP CONNECT.
4. Ajouter les moteurs correspondants et leurs tests réseau.
5. Tester chaque protocole sur appareil avant de l'afficher comme connectable.
