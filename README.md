# Partition lumineuse

Appli Android qui transforme un morceau de musique en partition de flashs lumineux, jouée avec le flash du téléphone ou l'écran.

## Ce qu'elle fait

- **Bibliothèque** : tes morceaux restent enregistrés dans l'appli, chacun avec sa partition.
- **6 modes** : Pulsation, Percussions, Basses, Vague, Hybride (façon Lumenate) et **Ma courbe**, où tu dessines toi-même la vitesse (de 0,1 à 60 flashs/s, plus lumière fixe et noir) et, si tu veux, l'intensité.
- **Séance** : écran noir, gros bouton Stop en bas, touches de volume pour arrêter (désactivable).
- **Réglages avancés** : plafond de fréquence, vitesse de l'hybride, durée de chaque flash, sensibilité, avance du flash, flash ou écran, test de vitesse du flash.

## Compiler

Chaque envoi sur GitHub lance la compilation (onglet **Actions**). Quand elle est verte, ouvre-la et télécharge l'archive **PartitionLumineuse-apk** en bas de la page : elle contient le fichier `.apk` à installer sur le téléphone.

Les versions sont toutes signées avec la même clé (`keystore/`), donc une nouvelle version s'installe par-dessus l'ancienne sans perdre tes morceaux.

## Organisation du code

- `app/src/main/assets/www/index.html` : toute l'interface, l'analyse de la musique et la fabrication des partitions.
- `app/src/main/java/.../MainActivity.java` : la partie Android (affichage, flash piloté en direct, touches de volume, partage, test de vitesse).
- `.github/workflows/build.yml` : la recette de compilation sur GitHub.

## Sécurité

Les lumières clignotantes peuvent déclencher des crises chez les personnes sensibles, surtout entre 15 et 25 flashs/s. L'appli affiche un avertissement au premier lancement et demande confirmation avant toute séance qui dépasse 12 flashs/s.
