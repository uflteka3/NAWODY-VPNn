# Conception du premier tunnel Xray Android

Statut : étude du contrat amont, aucune connexion VPN réelle implémentée.

## Contrat vérifié

- Dépendance épinglée : `XTLS/libXray@v1.261222.0`.
- API d'appel : `LibXray.invoke(String)`, enveloppe JSON `apiVersion: 3`.
- Android `VpnService.Builder.establish()` fournit un descripteur TUN.
- Xray Android lit ce FD depuis l'objet `env` situé à la racine du JSON Xray, clé `xray.tun.fd`. Un champ `env` ajouté à l'enveloppe Invoke est sans effet.
- Sur Android, `autoOutboundsInterface` doit désigner le nom de l'interface réseau physique utilisée par Xray : l'implémentation Android ne prend pas en charge la sélection automatique. La stratégie de choix et les changements Wi-Fi/mobile devront donc être gérés explicitement.
- Le code Android de Xray du tag amont duplique le FD avant de l'utiliser ; l'application conserve donc la propriété de son descripteur et doit le fermer lors du teardown.
- Le wrapper Android libXray expose `RegisterDialerController`, `RegisterListenerController`, `SetDNS` et `ResetDNS`. Les contrôleurs doivent déléguer à `VpnService.protect(fd)` pour éviter les boucles de routage.
- `SetDNS` configure le résolveur Go au niveau du processus. Il doit être appelé avant `runXray` avec un endpoint IP:port adapté et `ResetDNS` après l'arrêt du moteur.

## Cycle de vie à implémenter

1. Vérifier la permission utilisateur via `VpnService.prepare()`.
2. Démarrer le service VPN selon les exigences foreground Android applicables.
3. Construire l'interface avec une MTU définie, adresses IPv4/IPv6 et routes explicites.
4. Appeler `establish()`; si le résultat est null, échouer sans afficher connecté.
5. Enregistrer les contrôleurs de sockets et le DNS avant de lancer Xray.
6. Partir d'une configuration Xray validée, y ajouter `env.xray.tun.fd` avec le FD courant et ajouter un inbound TUN compatible avec le schéma du tag épinglé.
7. Appeler `testXray`, puis `runXray`; vérifier `getXrayState` avant de publier l'état connecté.
8. À l'arrêt ou en cas d'erreur : arrêter Xray, réinitialiser DNS, fermer le descripteur TUN, retirer la notification et publier l'état arrêté.
9. Gérer les appels répétés, l'arrêt du processus, les changements réseau et les erreurs partielles sans laisser de TUN orphelin.

## Points non encore validés

- Les signatures Java/Kotlin générées par gomobile pour les interfaces et méthodes de contrôleur doivent être inspectées dans l'AAR construit par CI avant utilisation. Le workflow CI a maintenant une étape `javap` qui imprime ces signatures après génération de l'AAR.
- La configuration d'inbound TUN exacte doit être validée contre le Xray-core embarqué par ce tag, et non contre une documentation de branche mobile.
- Les adresses, routes, DNS, MTU, comportement IPv6 et protection socket doivent être testés sur appareils Android réels.
- Il faut prouver le passage de trafic réel, les fuites DNS/IPv6, la reconnexion et l'arrêt propre avant de déclarer le moteur utilisable.

## Sources amont

- libXray : https://github.com/XTLS/libXray/tree/v1.261222.0
- Wrapper Android : https://github.com/XTLS/libXray/blob/v1.261222.0/android_wrapper.go
- Xray TUN : https://github.com/XTLS/Xray-core/tree/main/proxy/tun

Ce document est un contrat de conception et une liste de vérifications, pas une preuve de fonctionnement.
