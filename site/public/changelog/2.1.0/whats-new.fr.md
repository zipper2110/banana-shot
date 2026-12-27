# BananaShot 2.1.0

## La détection trouve plus de points

![Plus d’options dans l’onglet Détecter : le temps avant et après l’échange, Chercher les points manqués et Utiliser le GPU](options.png)

La détection regarde maintenant une deuxième fois les trous entre les points qu’elle a trouvés. Dans nos tests, elle trouve maintenant environ 99 % des points. Elle en affiche certains comme points possibles, et c’est vous qui décidez.

Ce deuxième passage prend plus de temps. Pour aller plus vite, ouvrez **Plus d’options** dans l’onglet Détecter et désactivez **Chercher les points manqués**.

## Elle peut utiliser votre carte graphique

Sur un PC Windows avec une carte graphique dédiée, ou sur un Mac avec Apple Silicon, la détection peut maintenant tourner sur la carte graphique. Sur notre portable de test, une heure de vidéo a pris de 30 à 40 minutes avec la carte graphique, et environ 50 minutes ou plus sans elle. Si la carte graphique ne fonctionne pas bien, l’app utilise le processeur.

## Qui sert, et de quel côté

La détection lit maintenant le serveur et le côté du service dans beaucoup plus de points. Dans un match de test, elle a trouvé le serveur dans 149 points sur 150 (98 dans la 2.0.0). Quand le service ne correspond pas au score, la revue vous indique où l’erreur peut se trouver.

## Petites améliorations et corrections

- Les vidéos avec des points trouvés par la détection ont maintenant un petit filigrane BananaShot. Il aide plus de gens à découvrir l’app. Vous pouvez le désactiver à tout moment, gratuitement, dans **Réglages du tableau de score**.
- Plusieurs fichiers vidéo d’un match peuvent maintenant avoir une autre fréquence d’images (par exemple 30 et 50 fps), un autre son, ou pas de son. L’export peut utiliser la fréquence d’images la plus élevée des fichiers. Si un fichier a une autre taille d’image, une autre rotation ou un autre format vidéo, l’app vous dit lequel.
- **Plus d’options** dans l’onglet Détecter : le temps avant et après chaque échange, **Chercher les points manqués** et **Utiliser le GPU**. Si l’app est nouvelle pour vous, chaque point commence 0,5 s avant l’échange.
- Le temps affiché sur le bouton **Lancer la détection** suit vos choix.
- Si une détection se passe mal, l’app peut vous demander ce qui n’a pas marché. Rien n’est envoyé avant que vous cliquiez sur **Envoyer**.
- Windows : s’il manque un fichier de la détection, l’app vous dit lequel et quoi faire.
- Dans Couleurs et Cadrage, la barre de lecture affiche maintenant seulement la partie gardée de la vidéo, comme dans l’onglet Points.
