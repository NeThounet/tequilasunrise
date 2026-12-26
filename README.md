# SUNRISE lot 0 : son progressif (haut-parleur du téléphone)

## Obtenir l’APK
- GitHub : créer un dépôt privé, y déposer le contenu de ce dossier (avec `.github`), ouvrir l’onglet Actions, puis télécharger `sunrise-lot0`.
- Ou Android Studio récent : ouvrir le dossier, puis Build > Build APK.

## Installation
Ouvrir l’APK sur le Z Fold 8 et autoriser l’installation. Accepter les notifications.
Désinstaller la version précédente si la mise à jour est refusée (clé de debug différente).

## Tests (débrancher Bluetooth et casque)
| N° | Scénario | Réglage | Réussi si |
|---|---|---|---|
| 1 | Tester maintenant | 2 → 65 %, 2 min | montée sans paliers |
| 2 | Écran éteint, verrouillé | démarrage dans 5 min | son à l’heure, montée complète |
| 3 | Application balayée des récentes | idem | idem |
| 4 | Redémarrer sans déverrouiller | démarrage dans 10 min | son à l’heure |
| 5 | Nuit complète, en charge | démarrage dans 480 min | son à l’heure |
| 6 | Ne pas déranger activé | 5 min | son audible |

Me renvoyer le journal affiché, et pour chaque test : réussi ou non, et ce que vous avez entendu.
