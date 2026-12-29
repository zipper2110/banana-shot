# BananaShot 2.1.0

## La détection trouve plus de points

![Plus d’options dans l’onglet Détecter : le temps avant et après l’échange, Chercher les points manqués et Utiliser le GPU](options.png)

La détection regarde maintenant une deuxième fois les trous entre les points qu’elle a trouvés. Dans nos tests, elle trouve maintenant environ 99 % des points. Elle en affiche certains comme points possibles, et c’est vous qui décidez.

Ce deuxième passage prend plus de temps. Pour aller plus vite, avec moins de précision, ouvrez **Plus d’options** dans l’onglet Détecter et désactivez **Chercher les points manqués**.

## Elle peut utiliser votre carte graphique

![Une balle de tennis au-dessus d’une puce électronique lumineuse](gpu.png)

Sur Windows comme sur Mac, la détection peut maintenant tourner sur la carte graphique. Dans nos tests, elle a pris environ 50 % de temps en moins. Si la carte graphique ne fonctionne pas bien, l’app utilise le processeur.

## Qui sert, et de quel côté

La détection lit maintenant le serveur et le côté du service dans beaucoup plus de points. Dans nos tests, elle trouve maintenant le serveur dans environ 98 % des points, contre environ 65 % dans la 2.0.0. Quand le service ne correspond pas au score, la revue vous indique où l’erreur peut se trouver.

## Chaque point dans sa propre vidéo

Vous voulez finir la vidéo dans un autre logiciel de montage ? Dans l’onglet Export, choisissez **Points seulement** ou **Favoris seulement**, cliquez sur la flèche à côté de **Lancer l’export**, puis choisissez **Exporter les points en vidéos séparées**. Chaque point devient un fichier à part, avec le tableau de score et les commentaires s’ils sont activés.

## Des fichiers vidéo différents dans un même match

Nos utilisateurs nous l’ont demandé. Les fichiers vidéo d’un match peuvent maintenant avoir une autre fréquence d’images (par exemple 30 et 50 fps), un autre son, ou pas de son. L’export peut utiliser la fréquence d’images la plus élevée des fichiers. Si un fichier a une autre taille d’image, une autre rotation ou un autre format vidéo, l’app vous dit lequel.

Nous n’avons pas nous-mêmes de fichiers vidéo de ce type. Si vous en avez, essayez-les et dites-nous comment ça marche : ouvrez **Plus**, puis **Contact**, et cliquez sur **Envoyer un avis**.

## Petites améliorations et corrections

- Dans Couleurs et Cadrage, la barre de lecture affiche maintenant seulement la partie gardée de la vidéo, comme dans l’onglet Points.
- Aperçu de l’export : vous pouvez agrandir la fenêtre, elle affiche le numéro du point en cours de lecture, et **Aller au point** ouvre ce point dans l’onglet Points.
- Les projets des autres sports n’ont plus l’onglet Détecter. Nous sommes désolés d’avoir donné l’impression que la détection pouvait marcher avec d’autres sports. Elle est seulement pour le tennis, et malheureusement nous ne pouvons pas la proposer pour d’autres sports pour le moment.
- **Plus d’options** dans l’onglet Détecter : le temps avant et après chaque échange, **Chercher les points manqués** et **Utiliser le GPU**. Si l’app est nouvelle pour vous, chaque point commence 0,5 s avant l’échange.
- Le temps affiché sur le bouton **Lancer la détection** suit vos choix.
- Si une détection se passe mal, l’app peut vous demander ce qui n’a pas marché. Rien n’est envoyé avant que vous cliquiez sur **Envoyer**.
- Windows : s’il manque un fichier de la détection, l’app vous dit lequel et quoi faire.
- Revue : l’étoile et la touche A mettent un point en favori, comme dans l’onglet Points. Quand tous les points sont revus, vous pouvez terminer la revue, et les points possibles restent enregistrés.
- Revue : un clic sur un gagnant pour un point possible en fait maintenant un point avec ce gagnant. Avant, le clic allait au point précédent.
- Le temps restant d’une détection est plus proche du temps réel, et la barre de progression ne recule plus.
- Si vous recadrez une vidéo filmée avec votre téléphone à la verticale, le recadrage coupe maintenant la bonne partie de l’image, dans l’aperçu et dans l’export.
- Les vidéos avec des points trouvés par la détection ont maintenant un petit filigrane BananaShot. Il aide plus de gens à découvrir l’app. Vous pouvez le désactiver à tout moment, gratuitement, dans **Réglages du tableau de score**.
