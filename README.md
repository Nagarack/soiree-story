# Soirée Story — appli Android

Tu remplis le thème, la date, l'heure, le lieu et les détails. L'appli génère une affiche de story (1080×1920) illustrée selon ton thème, puis l'envoie dans l'écran Story d'Instagram puis de Facebook.

## Obtenir l'APK (gratuit, environ 5 minutes)

1. Crée un compte sur https://github.com si tu n'en as pas.
2. Clique sur **New repository**, nomme-le `soiree-story`, puis **Create repository**.
3. Sur la page du dépôt, clique sur **uploading an existing file**, puis glisse **tout le contenu** du dossier `SoireeStory` décompressé (y compris le dossier `.github`). Clique ensuite sur **Commit changes**.
   - Sur Mac, le dossier `.github` est caché : appuie sur `Cmd + Maj + .` dans le Finder pour l'afficher.
4. Ouvre l'onglet **Actions** : la compilation démarre toute seule (environ 4 minutes).
5. Quand c'est vert, va dans **Releases** (à droite sur la page du dépôt) et télécharge **SoireeStory.apk** depuis ton téléphone.
6. Ouvre le fichier sur le téléphone. Android te demandera d'autoriser l'installation d'applis provenant de cette source : accepte.

## Installer l'appli (pour toi et tes amis)

1. Sur un téléphone Android, ouvre :
   https://github.com/Nagarack/soiree-story/releases/download/latest/SoireeStory.apk
2. Ouvre le fichier téléchargé et accepte « Autoriser les applis de cette source ».
3. Pour une nouvelle version, ouvre le même lien et installe-la par-dessus : l'agenda est conservé.
4. Chacun crée sa propre clé Pollinations gratuite (https://enter.pollinations.ai/keys) et la colle dans ⚙.
   Ne partage pas ta clé : tes amis utiliseraient ton crédit.

L'appli ne fonctionne que sur Android (pas sur iPhone).

## Publication en story

- **Instagram** : l'image s'ouvre directement dans l'éditeur de story. Il te reste à appuyer sur « Votre story ».
- **Facebook** : l'appli revient toute seule puis ouvre la story Facebook.
- Pour ouvrir l'écran story directement, Meta exige un **Facebook App ID** (gratuit) :
  developers.facebook.com → Mes applications → Créer une application → copie l'App ID → colle-le dans ⚙ dans l'appli.
  Sans App ID, l'appli passe par le partage classique, et tu choisis « Story » toi-même.

## Aperçu

- Après la génération, touche l'image ou **👁 Aperçu plein écran** : la story s'affiche en grand avec l'interface Instagram simulée (barre de progression, nom du compte, barre « Envoyer un message »). Tu vois ainsi que rien n'est masqué.
- Touche l'image pour afficher ou masquer cette interface.
- Depuis l'aperçu : **Modifier** te ramène au formulaire et **Publier** lance la story.

## Image

- L'illustration est créée par IA à partir de ton thème, via Pollinations.ai (gratuit, sans compte).
- Le bouton 🎲 génère une autre version avec le même thème.
- Hors connexion, un fond graphique aux couleurs du thème est utilisé (Noël, Halloween, disco, tropical, chic, techno, etc.).
- Le texte est placé en dehors des zones masquées par l'interface d'Instagram.
