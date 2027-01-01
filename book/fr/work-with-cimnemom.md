---
original: "1d90ff55a065"
---

# Travailler avec cimnemom

**cimnemom est en pleine reconstruction : cette page décrit encore la première version.**

Versions, fusions, contextes, résultats trop anciens : ce livre en parle, et [cimnemom](https://github.com/arne-bdt/cimnemom), le serveur qui l’accompagne, s’en occupe au quotidien. Cette page est une visite guidée de son interface web. Vous n’en avez pas besoin pour lire le livre.

C’est un projet jeune, pas encore mûr pour la production. Faites donc la visite avec des données d’exemple. L’interface est en anglais : les noms des pages et des boutons restent ici tels que vous les voyez à l’écran.

## Démarrer la démo {#start-the-demo}

Il vous faut Docker avec Compose et une copie du [dépôt](https://github.com/arne-bdt/cimnemom). Cette commande construit et démarre tout. La première fois, armez-vous de patience.

```sh
docker compose -f backup/compose.demo.yaml up --build --wait
```

Ouvrez `http://localhost:8080`. La démo contient deux jeux de données, et vous aurez besoin des deux :

| Jeu de données | Ce qu’il contient |
|---|---|
| `demo` | Les **données structurelles** (master data) : comment les réseaux de Svedala et de Belgovia sont construits, avec trois projets qui les modifient. Ni charges, ni instants. |
| `demo-study` | Une **étude** de ces réseaux : les charges, la production et les tensions d’une nuit d’été. C’est ici que l’on calcule. |

La démo a aussi quelques règles et quatre utilisateurs. Vous trouverez leur mot de passe dans le [README](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/first-system.md#try-the-demo).

| Utilisateur | Rôle | Pendant cette visite |
|---|---|---|
| `uma` | Model user (utilisatrice) | Lit |
| `mona` | Modeler (modélisatrice) | Modifie des données dans des branches, et demande une relecture |
| `max` | Model manager (responsable des modèles) | Approuve les modifications pour la branche `main` |
| `ada` | Model administrator (administratrice) | Gère les schémas, les règles, les jeux de données et les droits d’accès |

Connectez-vous d’abord en tant que `mona`. Pour être aussi `max` en même temps, ouvrez une fenêtre de navigation privée.

::: warning La démo et les exemples de ce livre
La démo demande de s’authentifier, et ce livre n’envoie jamais de mot de passe ni de jeton. **Utiliser mon point d’accès** ne fonctionne donc pas avec la démo. Pour [interroger votre propre réseau](./own-data), démarrez cimnemom sans authentification sur votre ordinateur.
:::

## S’orienter {#find-your-way}

Le menu regroupe les pages par type de travail. En haut de chaque page, une barre vous permet de choisir le jeu de données (**Dataset**) et la version (**Version**). « Current data (main) » est la version que tous les utilisateurs partagent. Les autres versions portent les noms des projets et des modifications, avec le nom de la branche entre parenthèses. Le bouton « ? » explique la page et renvoie à un chapitre de ce livre.

Le reste de la barre dépend du type de jeu de données :

- **Pour des données structurelles**, elle affiche « Today » (aujourd’hui). Un poste ne change pas d’une heure à l’autre : il n’y a donc pas d’heure à choisir. Mais vous pouvez choisir une date ultérieure, et vous voyez alors [le réseau du futur](#plan-the-grid-of-the-future).
- **Pour une étude**, elle affiche l’instant avec son fuseau horaire, et les données structurelles dont l’étude est issue. Sa version habituelle s’appelle « Study data (main) ».

Perdu ? Allez sur « Start ». Vous y voyez combien de postes, de lignes et de charges le réseau contient, votre travail en cours, les relectures qui vous attendent, les problèmes dans les données et les dernières modifications.

## Importer vos données {#bring-in-your-data}

*Le problème : un fichier CIMXML ne dit pas quelles valeurs sont des nombres, et les modèles dépendent les uns des autres.*

Dans la démo, cette étape est déjà faite. Pour votre propre réseau, utilisez une installation sans authentification, où vous avez tous les droits. Les trois premières étapes se passent sur la page « Datasets » (groupe « Manage » du menu), les autres sur « Import and export » :

1. **Un jeu de données.** Entrez un nom, choisissez le type « Master data » (données structurelles) et cliquez sur « New dataset ». C’est un conteneur qui a son propre historique.
2. **Les schémas.** Cliquez sur « Add schemas » et prenez les fichiers RDFS de vos profils chez [ENTSO-E](https://github.com/entsoe/CGMES-AP). Ils forment le [dictionnaire](./dictionary) : c’est là que le serveur apprend les types et les unités.
3. **Les profils.** C’est vous, et non le serveur, qui décidez de ce qui va dans les données structurelles. Le tableau « Profiles » vous pose deux questions par profil. Figure-t-il dans les données structurelles ? Et dans une étude, pour quelle durée un fichier est-il valable : toute l’étude, un jour, une heure, 15 minutes, ou seulement l’instant exact qu’il indique ? En général, EQ figure dans les données structurelles et vaut pour toute l’étude, tandis que SSH n’existe que dans les études.
4. **Les données communes et les frontières.** Ce sont les objets que [tous les réseaux partagent](./boundaries).
5. **Les réseaux.** EQ, et tous les autres fichiers destinés aux données structurelles.
6. **Une étude.** SSH, TP et SV disent comment le réseau est exploité à un instant donné. Leur place est dans une étude.

Vous avez tout dans une seule archive ZIP ? Prenez-la telle quelle. La page repère les fichiers qui n’ont pas leur place dans les données structurelles, n’importe rien pour le moment et vous demande quoi faire. Cliquez sur « Import only the files for the master data » (n’importer que les fichiers destinés aux données structurelles). Pour le reste, cliquez ensuite sur « Import this file into a study ». Le formulaire de la nouvelle étude s’ouvre : votre archive et les bonnes dates y sont déjà. Vous avez oublié un profil dans le tableau ? La page vous pose la question ici, puis l’importation reprend.

Et si un fichier ne concerne que l’année prochaine ? La page vous demande alors : « Does this file contain a planned change? » (Ce fichier contient-il une modification prévue ?) Les données structurelles montrent toujours le réseau d’aujourd’hui. Si vous répondez oui, le fichier va donc dans un [projet](#plan-the-grid-of-the-future).

Pour les étapes 4 et 5, utilisez « Import models ». Regardez d’abord le champ « Content ». La valeur habituelle est « as the header tells » (comme l’indique l’en-tête). Mais un modèle de frontière CGMES 3.0 qui a encore l’ancien en-tête `md:FullModel` peut ressembler à un réseau. Pour un tel fichier, choisissez « boundary ». Pour des données communes avec cet en-tête, choisissez « common data ».

Chaque fichier ou archive devient un **commit** : une version avec un auteur, une heure et un message. Rien n’est écrasé. Vous retrouvez tous les commits sur la page « History », et « Models » montre quel modèle existe pour quel instant.

**Quand pouvez-vous supprimer vos fichiers ?** La page montre où en est chacun. Dès que le serveur a lu un fichier, celui-ci est *readable* (lisible) : vous et vos collègues pouvez déjà travailler avec les données, pendant que le serveur les écrit encore sur son disque. Seul *saved* (enregistré) signifie que les données survivent aussi à une coupure de courant. Gardez donc vos fichiers jusque-là. Vous pouvez quitter la page entre-temps, mais attendez que le serveur ait reçu tous les fichiers.

Il arrive qu’un enregistrement échoue, par exemple si le serveur s’arrête au mauvais moment. Les données, pourtant déjà visibles, disparaissent alors, et le fichier est *not saved* (non enregistré). La page vous dit pourquoi, et votre page « Start » vous le rappelle pendant une semaine. Renvoyez les mêmes fichiers, et le rappel disparaît. Si votre archive ZIP contient des fichiers incorrects, rien n’est importé, et un tableau vous dit ce qui ne va pas dans chacun d’eux.

Que se passe-t-il si deux collègues envoient chacun une [différence](./differences), et que tous deux sont partis de la même version ? D’ordinaire, c’est le dernier fichier qui l’emporte, et le travail du premier collègue disparaît sans un mot. Ici, le serveur arrête le deuxième fichier. Cliquez sur « Combine the changes » pour voir ce qu’il contient, puis sur « Save into main » pour réunir les deux versions. Vous n’avez à trancher que si elles modifient la même valeur.

**Un import a toujours le dernier mot.** Imaginez : vous corrigez une ligne dans `main`, puis la livraison suivante arrive sans votre correction. Ce sont alors les nouvelles données qui s’appliquent, et il ne reste de votre correction qu’une trace dans l’historique. Le serveur ne vous avertit pas. Ne faites donc pas vos propres modifications là où arrivent les livraisons. Procédez plutôt dans cet ordre :

1. Faites vos modifications dans une branche à part. Le mieux est de créer un [projet](#plan-the-grid-of-the-future).
2. Importez les nouvelles données dans la branche parente, en général `main`.
3. Dans le projet, cliquez sur « Update from main ». Vos modifications viennent alors se poser sur les nouvelles données. Si les deux côtés ont modifié la même valeur, c’est vous qui décidez.
4. Fusionnez le projet dans la branche parente. Maintenant, les données les plus récentes contiennent vos modifications.

Pourquoi un projet, et pas seulement une branche ? Pour une petite correction, une branche suffit. Les données structurelles ne sont rattachées à aucun instant : votre correction vaudra donc encore la semaine prochaine. Un projet offre davantage : une date, le bouton « Update from main », et un avertissement si quelqu’un d’autre a des plans pour les mêmes objets.

Pas encore de données pour demain ? Dans une étude, tout en bas de la page « Models », vous pouvez copier les données d’entrée d’un instant vers un nouvel instant du scénario (scenario time). Les charges d’aujourd’hui sont un bon point de départ pour demain.

## Trouver et comprendre les données {#find-and-understand-data}

*Le problème : un disjoncteur figure dans plusieurs fichiers, et aucun d’eux ne raconte toute l’histoire.*

Trois chemins mènent à un objet :

- **Search** cherche un nom, un type ou un identifiant. Les premières propositions s’affichent pendant que vous écrivez : « line » vous donne tous les tronçons de ligne. Une étoile remplace n’importe quel texte, par exemple `T1*`. Sur toutes les pages, la touche `/` ouvre la recherche.
- **Data** présente d’abord les équipements courants, avec leur nombre, puis tous les types. Un type général englobe ses types particuliers : « Energy consumer » contient aussi les « conform loads ». Choisissez un type pour voir ses objets, et cliquez sur « Show as a table » pour les afficher avec les colonnes de votre choix.
- **Grid structure** (structure du réseau), une vue de « Data », part d’une région et descend vers ses postes et leurs niveaux de tension.

Vos collègues de la cartographie ne disent pas « T1 », ils disent « 4711 ». Sous « Import and export », vous pouvez charger pour chaque système la liste de ses noms. La recherche trouve alors aussi le transformateur sous le nom de 4711, et sa page montre les deux noms. La liste vous apprend même autre chose : un nom sans objet révèle un écart entre les deux systèmes.

La page d’un objet rassemble ce que les [profils](./profiles) ont séparé. Le premier tableau, en général « Core Equipment », vient du profil qui crée l’objet, et les autres le complètent. À côté de chaque valeur, un mot-clé comme EQ ou SSH vous dit d’où elle vient. Les noms soulignés en pointillé ont une description tirée du schéma. En bas de la page, vous voyez quels objets font référence à celui-ci.

« Diagrams » montre les mêmes objets sur un schéma ou une carte, si les données contiennent [DL ou GL](./exchange#a-drawing-and-a-map). Sinon, « Make a diagram » dessine un nouveau schéma à partir des raccordements décrits dans les données.

## Modifier et enregistrer {#change-and-save}

*Le problème : une modification à moitié terminée ne doit pas gêner les autres.*

En tant que `mona`, ouvrez une ligne et cliquez sur « Edit ». Vous travaillez maintenant dans une copie privée. Modifiez la résistance et cliquez sur « Add to your changes ». L’ancienne valeur reste visible à côté de la nouvelle. Si l’écart est très grand, la page le signale : une virgule mal placée, cela arrive à tout le monde une fois dans sa vie. Modifiez autant d’objets que nécessaire. Pour répéter souvent la même modification, « Show as a table » va plus vite. Pour des centaines d’objets, [utilisez un tableur](#work-with-a-spreadsheet).

Il vous manque un objet ? Pendant que vous modifiez un poste, sa page propose la liste « Add a part ». Choisissez ce qu’il vous faut, par exemple un niveau de tension. Le nouvel objet est tout de suite rattaché à son poste.

En haut de l’écran, sur toutes les pages, vous voyez maintenant « Your changes » (vos modifications) avec leur nombre. Si vous êtes authentifié, vous les retrouvez aussi dans un autre navigateur. Cliquez sur ce lien quand vous êtes prêt. La page « Your changes » montre chaque objet modifié. Vous pouvez annuler les modifications une par une, ou les abandonner toutes avec « Discard … ». Quand le résultat vous convient, écrivez un message et cliquez sur « Save into main ». L’ensemble de vos modifications devient un seul commit.

Seul un « model manager » peut modifier `main`. Les modifications de `mona` vont donc dans une nouvelle branche, et la page lui propose un nom. Une [branche](./parallel-plans#do-it-every-day) est une suite de versions qui a son propre nom et existe à côté de `main`.

Et si quelqu’un a modifié la même valeur avant votre enregistrement ? Le serveur n’enregistre rien et montre les deux côtés. À vous de garder la bonne valeur. C’est la [fusion à 3 points](./parallel-plans#put-the-changes-together), avec un humain pour la partie difficile.

Vous vous êtes trompé ? Tant que vous n’avez pas enregistré, la page « History » montre chaque étape, et vous pouvez y effacer les plus récentes sans laisser de trace. Un commit enregistré, lui, reste dans l’historique, car d’autres utilisateurs s’en servent peut-être déjà. Cliquez sur « Undo » à côté de lui : la page montre d’abord ce que l’annulation change, puis crée un nouveau commit avec les modifications inverses. Si un commit ultérieur a modifié la même valeur, vous décidez quelle valeur est la bonne.

## Travailler avec un tableur {#work-with-a-spreadsheet}

*Le problème : deux cents nouvelles charges sont dans une liste, et personne ne veut remplir deux cents formulaires.*

Ouvrez un type sous « Data » et cliquez sur « Show as a table ». Le groupe « CSV file » fait le lien entre ce tableau et votre tableur :

1. Cliquez sur « Export ». Il n’y a pas encore d’objets de ce type ? Prenez alors « Empty file » : ce fichier vide a toutes les colonnes que le schéma connaît.
2. Modifiez le fichier dans votre tableur.
3. Cliquez sur « Edit », puis sur « Import ».

Tout dépend de ce que vous écrivez dans le fichier :

| Vous voulez | Écrivez |
|---|---|
| Modifier une valeur | La nouvelle valeur dans sa cellule |
| Supprimer une valeur | Rien : videz la cellule |
| Ajouter un objet | Une nouvelle ligne avec un `Identifier` vide |
| Supprimer un objet | `delete` dans la colonne `Action` |

Retirer une ligne du fichier ne supprime aucun objet. Vous pouvez donc ne garder que les dix lignes qui vous intéressent.

Une nouvelle charge doit appartenir à un niveau de tension. Au lieu de son identifiant, vous pouvez écrire son nom, à condition qu’un seul niveau porte ce nom. Les colonnes qui commencent par « Name of » sont là pour vous faciliter la lecture. L’import les ignore.

Votre tableur écrit-il `0,5` et non `0.5` ? Activez « Decimal comma » (virgule décimale) avant l’export et avant l’import. La page refuse alors un nombre comme `1.500`. Est-ce un et demi, ou mille cinq cents ? En devinant, on se tromperait une fois sur deux.

Avant que quoi que ce soit ne change, vous voyez un aperçu : combien d’objets sont nouveaux, modifiés, supprimés ou identiques, et chaque modification dans un tableau. Si une cellule est fausse, rien n’est importé, et la page indique sa ligne et sa colonne. « Add to your changes » met le tout dans votre copie privée, en une seule étape.

Attention aux fichiers qui contiennent de nouvelles lignes : si vous importez un tel fichier une deuxième fois, vous obtenez les mêmes charges en double. La page vous avertit. Pour modifier plus tard les nouvelles charges, exportez de nouveau le tableau : elles ont maintenant des identifiants.

## Valider {#validate}

*Le problème : une valeur peut avoir le bon type et n’avoir aucun sens.*

Allez sur « Validation », choisissez un jeu de règles, puis cliquez sur « Validate the data ». Un **jeu de règles** (rule set) est un groupe de [shapes SHACL](./validate-the-breakers) pour une tâche. Le rapport regroupe les résultats, et chacun mène à son objet.

La démo contient quelques règles d’exemple. L’une d’elles dit qu’une limite de courte durée ne doit pas être inférieure à la limite permanente. Vous avez déjà rencontré ce problème dans [Les nombres qui mentent](./numbers#is-the-line-overloaded).

Sur la page « Rules », un « model administrator » ajoute les shapes d’ENTSO-E ou d’autres. C’est aussi là que se règle le moment où un jeu de règles s’exécute. Il peut travailler en arrière-plan, ou bloquer une action s’il trouve une erreur.

Un rapport sans résultats ne signifie pas que le réseau est correct. Il signifie que [ces règles](./validity) n’ont rien trouvé.

## Les seuils de qualité {#quality-gates}

*Le problème : « Le réseau est-il assez bon ? » Assez bon pour quoi ?*

Un réseau sans données de court-circuit est inutilisable pour une étude de protection, et pourtant parfait pour un calcul de répartition. Une réponse unique pour tous les usages n’a donc pas de sens. Un **seuil de qualité** (quality gate) répond à la question pour un seul usage. C’est un jeu de règles auquel on a donné une étiquette, par exemple « Ready for power flow » (prêt pour le calcul de répartition).

La démo a un seuil pour chaque type de données. « Structure of the grid » contrôle la construction du réseau, dans les données structurelles et dans les projets. « Ready for power flow » contrôle l’étude : chaque charge a-t-elle une puissance ? Pour les données structurelles de la démo, la question n’aurait pas de sens, puisqu’aucune charge n’y a de puissance. C’est le champ « Applies to » qui dit à quoi s’applique un seuil.

Les pages « Start », « Validation », « Your changes », « Review » et la page d’un commit montrent chaque seuil avec l’une de ces réponses :

| État | Ce qu’il vous dit |
|---|---|
| ✔ Passed (franchi) | Les règles de ce seuil n’ont rien trouvé de bloquant. La page dit aussi combien d’ensembles de shapes ont été exécutés, et combien de règles sont désactivées. |
| ✖ Not passed (non franchi) | Une règle a trouvé un problème, une règle a produit une erreur, ou des données nécessaires manquent. C’est aussi le cas si votre EQ fait référence à un modèle de frontière que personne n’a importé. |
| ▲ Out of date (périmé) | Il y a un rapport, mais les données ou les règles ont changé depuis. |
| ○ Not examined (non contrôlé) | Personne n’a validé ces données, ou il n’y a pas de règles pour elles. |
| … Running (en cours) | Attendez un instant. |
| – You cannot read all data of this gate (vous ne pouvez pas lire toutes les données de ce seuil) | Certaines données vous sont cachées. Personne ne peut donc vous promettre que tout va bien. |

« Validate » contrôle tous les seuils qui n’ont pas de réponse à jour. Si votre jeu de données contient plusieurs réseaux, chacun a sa propre ligne. S’il contient de nombreux instants, ouvrez « All authorities and times » sur la page « Validation » pour les voir tous.

### Créer un seuil {#make-a-gate}

Il vous faut pour cela le droit « Rules ». Un « model administrator » l’a toujours, et peut le donner à votre rôle sur la page « Permissions ». Allez sur « Rules ». Sous les jeux de règles, vous trouvez deux ébauches : une pour un calcul de répartition et une pour un court-circuit. Les deux sont destinées aux études, car il leur faut des valeurs pour un instant donné. Une ébauche sélectionne les shapes de votre jeu de données d’après leurs profils. Elle ne sait rien de votre travail, et elle ne fait rien tant que vous ne l’avez pas enregistrée. Relisez-la comme la proposition d’un nouveau collègue.

Au début, un seuil issu d’une ébauche ne fait rien de lui-même : il ne donne une nouvelle réponse que lorsque quelqu’un clique sur « Validate ». Vous en voulez une après chaque modification ? Ouvrez les réglages du seuil, et mettez « Each commit on a branch » sur « in the background » (en arrière-plan). Le serveur fait alors le travail pendant que vous continuez.

Si le jeu de données n’a pas de shapes pour les profils nécessaires, la page vous dit lesquelles manquent. C’est le cas dans la démo, qui n’a que quelques règles. Ajoutez d’abord les shapes d’ENTSO-E.

### Quand une règle est trop stricte {#when-a-rule-is-too-strict}

Les règles publiées sont faites pour tout le monde. Parfois, l’une d’elles vous bloque pour une raison qui ne vous concerne pas. Ne touchez pas au fichier pour autant. Donnez plutôt à la règle une **gravité personnalisée** (own severity) dans votre seuil :

- Pour une seule règle, ouvrez un rapport. À côté de chaque groupe de résultats, un champ indique la gravité. Choisissez-en une autre, écrivez pourquoi, et enregistrez.
- Pour de nombreuses règles, ouvrez le jeu de règles sur la page « Rules ». Filtrez la liste, sélectionnez les règles, et fixez la gravité pour toutes à la fois.

Avec « Warning » (avertissement) et « Info », les résultats restent visibles, mais ils ne bloquent rien si le seuil ne tient compte que des violations. « Off » (désactivé) va plus loin : le serveur ne regarde même pas. Un problème éventuel passe alors inaperçu. C’est pourquoi le seuil dit toujours combien de règles sont désactivées, et le rapport précise lesquelles.

Vous devez donner une raison, et chaque rapport l’affiche à côté de la gravité publiée, avec votre nom. Dans deux ans, quelqu’un demandera pourquoi cette règle ne compte pas. Ce quelqu’un pourrait bien être vous.

Il vous faut une variante plus stricte et une autre plus souple ? « Copy » crée un deuxième seuil avec les mêmes gravités.

## Demander un deuxième avis {#ask-a-second-person}

*Le problème : on ne voit pas ses propres erreurs.*

Après avoir enregistré dans sa nouvelle branche, `mona` arrive sur la page « Review » (relecture), avec toutes les modifications de la branche. Le titre est déjà là, repris de son message. Il ne lui reste qu’à cliquer sur « Ask for a review ». Cela crée un **lot de modifications** (change set) : une proposition avec un état et un fil de commentaires.

C’est maintenant au tour de `max`. Le lot de modifications l’attend sur sa page « Start ». Il lit les modifications et a deux possibilités :

- « Approve and merge » (approuver et fusionner) intègre les modifications à `main`.
- « Reject » (refuser) les renvoie à `mona`. Il faut alors expliquer pourquoi dans un commentaire.

Si `mona` modifie sa branche entre-temps, la page le signale. Ainsi, personne n’approuve ce qu’il n’a pas vu.

## Planifier le réseau de demain {#plan-the-grid-of-the-future}

*Le problème : un nouveau poste sera prêt dans trois ans. Ses données doivent exister dès maintenant, mais pas dans le réseau d’aujourd’hui.*

Un **projet** est un plan avec une date cible et sa propre branche. Allez sur « Projects » et regardez la frise chronologique de la démo. Le tableau compare chaque projet avec les autres données. Voici deux de ses colonnes :

- « Parent » : quelqu’un a-t-il modifié les mêmes données dans `main` ?
- « Other projects » : deux plans modifient-ils les mêmes objets ? Dans la démo, deux projets donnent des noms différents au poste Alfavik. Ouvrez l’un des deux : la page dit qui doit se mettre d’accord, et comment vous pouvez résoudre le conflit.

Pour créer votre propre plan, cliquez sur « New project ». Il reçoit une nouvelle branche, ou vous lui donnez une branche qui contient déjà vos modifications. Sur la page du projet, « Edit the grid » mène à cette branche, où vous modifiez les données comme d’habitude. Si `main` reçoit un modèle plus récent, utilisez « Update from main ». Un « model manager » donne son accord avec « Agree », et fusionne le projet plus tard, quand le plan devient réalité.

Et à quoi ressemblera le réseau à une date donnée ? Dans la barre en haut de la page, cliquez sur « Today » et choisissez une date ultérieure. Celles des projets sont déjà dans la liste. Le serveur part de `main` et y ajoute tous les projets prévus jusque-là, même ceux que personne n’a encore approuvés. Vous parcourez alors le réseau du futur avec les pages habituelles. Vous ne pouvez pas le modifier, et rien ne change dans `main`. La barre indique combien de projets il contient, lesquels n’ont pas pu être intégrés, et pourquoi. Vous ne faites confiance qu’aux plans approuvés ? Cliquez sur « Show only agreed projects ».

Sur la page « Projects », « Future grid » fait le même calcul, et vous pouvez ensuite valider le résultat.

Le serveur supprime ce réseau au bout d’un certain temps. S’il vous le faut à nouveau, relancez simplement le calcul.

## Relier le réseau aux séries temporelles {#connect-the-grid-with-time-series}

*Le problème : un alternateur s’appelle `PLAN.NORTH.P` dans la prévision et G1 dans le réseau, et un seul collègue sait que les deux noms vont ensemble.*

Les programmes, les prévisions et les mesures sont en général dans une autre base de données, où leurs séries ont leurs propres noms. Une **mise en correspondance** (mapping) indique quelle série correspond à quelle valeur du réseau. Pour cimnemom, ce sont des données comme les autres, avec le mot-clé `TSM`. Vous pouvez donc les modifier, les faire relire et consulter leur historique, comme pour une ligne ou une charge.

Un « model administrator » prépare cela une fois pour toutes. Sur la page « Datasets », il y a une ligne pour `TSM` sous « Profiles from cimnemom ». Un bouton ajoute le profil et ses règles. La page « Time series » apparaît alors dans le menu.

Une mise en correspondance a trois types d’objets :

| Objet | Ce qu’il dit | Exemple |
|---|---|---|
| Provider (fournisseur) | Quel système possède la série | `PLANS`, dans le groupe `forecast` |
| Series (série) | Le nom exact dans ce système | `PLAN.NORTH.P` |
| Target (cible) | Quelle propriété de quel objet reçoit la valeur | La puissance active de G1 |

Une cible peut prendre une partie d’une série. Si un programme vaut pour une centrale avec deux machines identiques, chaque machine reçoit la part 0,5. Le facteur, lui, change l’unité ou le signe. Un programme qui compte la production en nombres positifs a besoin du facteur −1, car dans CIM [la production est négative](./numbers#the-sign-is-a-direction).

La page « Time series » pose ensuite les questions utiles. Qu’est-ce qui cloche ? Une série avec des parts de 0,5 et 0,4 perd un dixième de sa puissance. Qu’est-ce qui manque ? Pour chaque type, vous voyez combien d’objets ont une série, et dans une étude aussi quelle puissance n’en a pas. Cliquez sur une ligne, et les plus grosses lacunes apparaissent en tête. « Connect » crée une nouvelle cible pour les combler.

Vous pouvez aussi passer par le formulaire d’une charge ou d’une machine, dans la section « Values from series ». Une nouvelle machine et son programme entrent ainsi ensemble dans le réseau, en un seul commit.

Un objet sans série n’est pas toujours une erreur. Mais une machine de 500 MW sans le moindre programme, cela mérite un coup de fil.

::: info Pas encore complet
cimnemom ne lit pas encore les valeurs dans l’autre base de données. Aujourd’hui, la mise en correspondance est une documentation qu’un ordinateur peut contrôler.
:::

## Faire un essai sans risque {#try-something-without-a-risk}

*Le problème : pour répondre à un « et si… ? », il faut beaucoup de modifications que personne ne veut garder.*

Une **étude** (study) est une copie séparée du réseau pour une période. C’est un jeu de données à part entière. Sélectionnez les données structurelles, allez sur « Studies » et cliquez sur « New study … ». Vous avez deux questions à régler :

- **Quel réseau ?** Celui d’aujourd’hui, celui d’un projet, ou celui d’une date ultérieure.
- **Quelles données pour chaque instant** (« Data with times ») ? Elles viennent de fichiers, d’une livraison ou d’une autre étude. Dans la démo, choisissez « From a different study », puis `demo-study`. Sans elles, personne ne sait combien consomment les charges. Vos données structurelles contiennent des charges types ? L’étude s’en sert partout où elle n’a pas de valeurs à elle, et les pages vous le signalent par un ▲.

La page propose la période et le nom. Vérifiez-les, puis cliquez sur « Make the study ». Vous n’êtes pas obligé de tout copier : sous « Only a part of the data », vous pouvez laisser des profils de côté, ou vous limiter à certaines **autorités de modélisation** (authorities), c’est-à-dire aux gestionnaires dont les modèles vous intéressent.

La page « Start » de l’étude vous dit ensuite ce qui manque pour un calcul. Si vous lisez « Ready for a calculation », il ne manque rien. Sinon, une liste énumère les fichiers manquants et les objets sans valeurs, et vous mène à l’endroit où vous pouvez les compléter.

Modifiez ce que vous voulez. L’étude n’a aucun effet sur sa source, et de nouvelles données dans la source n’ont aucun effet sur l’étude. « Compare » montre ce que vous avez modifié depuis le début, ou ce qui est différent dans une deuxième étude. Sur la page « Compare », vous trouvez cela sous « Studies ».

Si vous supprimez un objet dans une étude, ses valeurs disparaissent aussi à tous les autres instants, par exemple sa puissance à chaque heure. Avant que vous ne cliquiez sur « Delete », la page montre combien de valeurs et d’instants cela concerne. Un seul « Undo » ramène le tout. Les résultats des calculs restent, y compris ceux de l’instant choisi, mais le serveur sait qu’ils sont périmés. Refaites le calcul pour en obtenir de nouveaux.

Alors, branche, projet ou étude ?

| Vous voulez | Utilisez |
|---|---|
| Corriger ou modifier le réseau d’aujourd’hui | Une branche et une relecture |
| Préparer une modification pour une date ultérieure | Un projet |
| Essayer d’autres hypothèses pour un jour ou une semaine | Une étude |
| Faire un calcul de répartition | Une étude, même pour un projet |

## Voir quelles versions vont ensemble {#see-which-versions-belong-together}

*Le problème : « prendre le fichier le plus récent de chaque profil » [donne une image fausse](./model-header#the-result-that-is-too-old).*

Avec des données structurelles, c’est simple : chaque modèle n’a qu’une version en vigueur. Une étude, elle, peut contenir de nombreux réseaux, de nombreuses heures et de nombreuses versions. Le **contexte** est la partie qui vous concerne en ce moment. Sur chaque page de données, la barre du haut montre les autorités de modélisation et l’instant du scénario, et c’est là que vous pouvez en changer. Si l’étude contient l’heure en cours, la page s’ouvre dessus, et la liste l’appelle « Now ». Sinon, vous retrouvez l’instant que vous avez consulté en dernier. L’adresse contient toujours cet instant : un lien envoyé aujourd’hui montrera encore les mêmes données demain. Le serveur procède alors ainsi :

1. Il prend les données d’entrée les plus récentes pour cet instant, par exemple EQ et SSH.
2. Il suit leurs liens vers les autres modèles dont elles ont besoin, comme le modèle de frontière.
3. Il n’ajoute un résultat, comme TP ou SV, que s’il a été établi exactement à partir de ces données d’entrée.

Le modèle de frontière suit [sa propre règle](./assembly#the-boundary-is-an-exception). Le serveur prend la version valable à l’instant du scénario, même si un en-tête cite encore une version plus ancienne. La page « Context » affiche alors une simple remarque. Il n’y a de problème que si un réseau utilise un objet qui ne figure plus dans cette version.

Si vous modifiez une charge, l’ancien SV disparaît du contexte. Ce n’est pas une erreur : ses tensions correspondent à un [état qui n’a plus cours](./power-flow#a-result-has-an-expiry-date). La page vous avertit alors : « The data is not complete. » (Les données ne sont pas complètes.) Le lien « Show the reasons » ouvre la page « Context ». Vous y voyez les modèles retenus, ceux qui ont été écartés, ceux qui manquent, et pourquoi.

Vous voulez revoir l’ancien résultat avec ses anciennes données d’entrée ? Sur cette page, cliquez sur « Start from the newest SV ». Le serveur part alors du résultat et prend exactement les versions qui ont servi à le calculer.

## Faire un calcul de répartition {#calculate-a-power-flow}

*Le problème : les données ont changé, et le résultat ne correspond plus.*

Un calcul de répartition se fait toujours dans une étude. Dans la démo, choisissez donc le jeu de données `demo-study` dans la barre. Si vous êtes dans les données structurelles, la page « Calculations » vous propose de créer une étude.

Allez sur « Calculations ». Choisissez un réseau et un instant, et jetez un œil aux paramètres. Si la page affiche déjà un résultat, « New calculation » ouvre le formulaire. Les valeurs proposées conviennent très bien pour commencer. Cliquez ensuite sur « Calculate ». Le calcul s’exécute dans un programme séparé, un **module**. cimnemom est livré avec un module pour PowSyBl, une bibliothèque open source pour les calculs de réseau. L’exploitant du serveur peut ajouter un deuxième module pour [Sparlectra](https://github.com/Welthulk/Sparlectra.jl). Vous pouvez alors calculer le même réseau avec les deux et comparer les résultats.

Si le calcul a [convergé](./power-flow#did-it-converge), vous lisez : « The power flow has a solution. » (Le calcul de répartition a une solution.) Les grands chiffres affichés en dessous répondent à la question suivante : le réseau est-il en sécurité ? Dans le tableau « Violated limits » (limites dépassées), vous trouvez ensuite chaque ligne trop chargée et chaque tension hors de ses limites.

Cliquez sur « Show » dans une ligne du tableau, et vous voyez l’objet sur un schéma, avec des couleurs pour le taux de charge. Si vos données ne contiennent pas de schéma de ce poste, la page en dessine un elle-même.

Au début, vous êtes seul à voir le résultat. À vous de décider de la suite :

- « Open » l’affiche avec toutes les pages habituelles.
- « Adopt into … » (le reprendre dans…) l’ajoute à vos modifications, à votre branche ou à une nouvelle branche.
- « Discard » le jette.

Sous « Details », vous trouvez la durée, les paramètres et d’autres nombres.

Et si un élément tombe en panne ? Pour examiner la [perte d’un élément à la fois](./power-flow#what-if-a-line-fails), choisissez le type de calcul « Outages (N-1) ». Le résultat est une liste d’aléas, les plus graves en premier. Il ne modifie aucune donnée. Pendant que le module travaille, une barre montre combien d’aléas sont terminés.

S’il n’y a pas de solution, la page vous dit pourquoi. Si les données ont de nombreux instants du scénario, un seul calcul peut en couvrir quelques-uns ou tous. Si l’un d’eux échoue, les autres continuent.

Quand le calcul couvre de nombreux instants, une deuxième question se pose : combien de temps le problème dure-t-il ? Une courbe montre le taux de charge le plus élevé à chaque instant. En dessous, chaque objet dont une limite est dépassée a ses barres, du début à la fin du problème, avec la pire valeur. Le tableau des instants commence par le pire, et non par minuit. Cliquez sur la courbe, ou déplacez-vous avec les touches fléchées, et ouvrez le réseau à cet instant.

Attention tout de même : si un instant a plus de 50 problèmes, seuls les plus importants sont dans la liste. La page vous prévient alors que les barres ne sont pas complètes.

Et qu’est-ce qui est *près* de sa limite ? Un objet sans barre peut quand même être à 99 %. Sous les barres, un tableau consacre une ligne à chaque objet et une colonne à chaque heure. Les limites dépassées viennent en premier ; « near the limit » montre ce qui n’en est pas loin. Chaque heure affiche sa pire valeur : une pointe de courte durée ne passe donc pas inaperçue. Cliquez sur l’heure pour voir tous ses quarts d’heure. Le petit schéma, à côté des problèmes les plus importants, montre où ils se trouvent : cinq problèmes autour d’un même poste ont souvent une seule cause.

Inutile de lancer votre propre calcul pour cela : la page « Results » montre la même chose à partir des données, même si les résultats viennent d’un fichier que quelqu’un d’autre vous a envoyé. Pas de résultat pour un instant, ou seulement un ancien ? La page vous dit de quels instants il s’agit, et leurs cases sont hachurées. « Aucune limite dépassée » et « aucun résultat » sont deux choses très différentes. Pour la même raison, la page compte les objets qu’elle n’a pas pu comparer, par exemple une ligne sans flux dans le fichier.

Calculer une journée entière prend un certain temps, mais vous n’êtes pas obligé d’attendre sur cette page. L’onglet « Your calculations » montre tout ce que vous avez lancé, dans tous les jeux de données : ce qui attend, ce qui tourne, ce qui a échoué et pourquoi. Vous pouvez aussi y arrêter un calcul, par exemple parce que vous vous êtes trompé de jour.

### Un deuxième transformateur serait-il utile ? {#would-a-second-transformer-help}

Dans `demo-study`, le transformateur CT31_T401 de Svedala figure dans le tableau : il dépasse 100 % de sa limite. Ouvrez-le, cliquez sur « Copy », et entrez un nom. La page montre ce qui sera copié avec lui : deux bornes, deux extrémités, deux ensembles de limites. Tous reçoivent de nouveaux identifiants, et la copie a les mêmes raccordements. C’est ce que veut dire « en parallèle » dans les données. Refaites le calcul : la surcharge a disparu.

C’était un essai rapide, et il ne quitte pas l’étude. Pour un vrai plan, le transformateur doit figurer dans les données structurelles. Dans la démo, quelqu’un s’en est déjà chargé : allez dans `demo` et ouvrez le projet « Second transformer in Stenforsen ». Cliquez sur « Make a study … », reprenez les charges et la production de `demo-study`, et lancez le calcul. Le taux de charge le plus élevé passe d’environ 127 % à 89 %, et plus aucune limite n’est dépassée.

L’étude signale aussi que quelques objets n’ont pas encore de valeurs. C’est normal : personne n’a de mesures pour un transformateur qui n’existe pas. Le calcul trouve quand même une solution. Mais complétez ces valeurs avant de commander le transformateur.

### Où y a-t-il de la place pour un parc solaire ? {#where-is-space-for-a-solar-park}

Quelqu’un veut raccorder 20 MW. Où le réseau peut-il les accueillir ? Choisissez le type de calcul « Capacity for connections », puis « GENERATION » (production) pour le nouveau raccordement. Le module essaie chaque niveau de tension : il y ajoute de la puissance jusqu’à ce qu’une ligne, un transformateur ou une tension sorte de ses limites. Le tableau montre, en mégawatts, la puissance que chaque endroit peut encore accueillir, et ce qui empêche d’aller plus loin.

En général, c’est une ligne, un transformateur ou une tension. « also without the connection » (même sans le raccordement) signifie que la limite est déjà dépassée aujourd’hui, et que votre parc aggrave la situation. Il peut y avoir d’autres raisons :

- **Les alternateurs n’ont plus de réserve.** Si vous raccordez une charge, quelqu’un doit fournir sa puissance. Quand tous les alternateurs sont à leur maximum, ce n’est pas l’endroit lui-même qui pose problème.
- **Au-delà, plus de solution.** Si l’on ajoute encore de la puissance, le calcul de répartition ne trouve plus d’état possible pour le réseau. Regardez les tensions près de cet endroit.
- **La plus grande puissance examinée est atteinte.** La recherche s’est arrêtée à la valeur que vous avez entrée. L’endroit peut accueillir cette puissance, et peut-être davantage.

Si les données d’un réseau ne contiennent aucune limite, vous obtenez partout la plus grande puissance examinée. Ce n’est pas une bonne nouvelle : cela veut dire que des données manquent. N’attendez pas non plus une précision au mégawatt : la recherche s’arrête dès que la valeur est connue à 2 % près.

Lisez ces nombres avec prudence. Chacun suppose que personne d’autre ne raccorde quoi que ce soit. Deux parcs peuvent très bien trouver leur place chacun de leur côté, mais pas ensemble. Et le calcul suppose que tous les éléments sont en service : quand [une ligne a déclenché](./power-flow#what-if-a-line-fails), il y a moins de place.

### Qu’est-ce qui a changé depuis l’heure précédente ? {#what-changed-since-the-last-hour}

Le calcul d’hier avait une solution, et celui d’aujourd’hui n’en a pas. Allez sur « Compare » et choisissez les deux instants sous « Versions and times ». Le premier tableau montre toutes les propriétés qui diffèrent : la puissance active de 73 charges, par exemple, avec une somme de +2 084 MW. Cliquez sur cette ligne, et les plus grands écarts apparaissent en tête. En général, vous tenez alors votre coupable.

La même page compare deux versions, ou les résultats de deux calculs. Changez un paramètre, refaites le calcul, et cliquez sur « Compare ».

### D’où viennent les nombres {#where-the-numbers-come-from}

L’historique garde le module, sa version, les paramètres que vous avez changés et la version des données d’entrée. L’année prochaine, vous pourrez donc encore dire d’où viennent les nombres.

## Confier la routine à un workflow {#let-a-workflow-do-the-routine}

*Le problème : copier, valider, calculer. Chaque matin les trois mêmes étapes, et on en oublie toujours une.*

Un **workflow** (flux de travail) est une liste d’étapes que le serveur exécute pour vous. Vous le lancez et vous fermez le navigateur. Le serveur continue, même après un redémarrage. Tout se passe sur la page « Workflows ».

Il y a deux types de workflows, un pour chaque type de données :

| Données | Ce que leurs workflows peuvent faire |
|---|---|
| Données structurelles : le réseau, sans rattachement à un jour précis | Les valider, sur `main` ou sur la branche d’un projet |
| Une étude : une copie pour une période | Créer la copie, la valider, et faire des calculs de répartition, des analyses des aléas (N-1) ou des calculs de capacité d’accueil |

Vous ne voyez que les workflows qui conviennent à votre jeu de données. Personne ne peut donc lancer par mégarde un calcul de répartition sur des données structurelles : elles ne contiennent aucune charge qui corresponde à un instant.

Chaque jeu de données propose d’emblée un workflow pour les études : « Basic steps for a study » (les étapes de base d’une étude). Il copie les données structurelles et les valide. Ensuite, il interroge deux petits programmes. Le premier dit quelle version de CGMES l’étude contient. Le second dit si les tensions sont déjà calculées pour chaque instant. Le workflow ne calcule la répartition que s’il manque un résultat.

Dans la démo, un workflow ne peut rien faire sans l’accord d’un administrateur. En tant que `ada`, ouvrez donc la page de ce workflow, ajoutez l’autorisation qui manque et approuvez la définition.

Redevenez maintenant `mona` et créez une étude de `demo`, avec les charges et la production de `demo-study`. Dans le champ « After the copy » (après la copie), le workflow est déjà sélectionné. Choisissez l’autorité de modélisation à laquelle appartiendra le résultat, puis cliquez sur « Make the study ». Vous arrivez sur la page de l’**exécution** (run), où vous suivez le déroulement du workflow. Chaque étape vous dit ce qu’elle fait, combien de temps il lui faut et ce qu’elle a trouvé, avec un lien vers son commit, ses rapports ou son calcul. Tant que l’exécution n’est pas terminée, chaque page de l’étude vous rappelle que les données peuvent encore changer.

La nouvelle étude a repris les charges de l’autre, mais pas ses résultats : ils appartiennent à une autre copie du réseau. Le workflow calcule donc la répartition. Relancez maintenant le même workflow dans la nouvelle étude, depuis la page « Workflows ». Cette fois, le calcul de répartition est marqué « not necessary » (pas nécessaire), et la raison est indiquée : il y a un résultat pour chaque instant. Modifiez une charge, lancez-le une troisième fois, et le serveur calcule de nouveau. L’ancien résultat ne compte plus.

Une exécution peut aussi être **réussie, avec des remarques** (successful, with remarks). Il s’est alors passé quelque chose qui mérite votre attention, par exemple une erreur dans les données qui n’a pas empêché les autres étapes de se dérouler.

### Vos propres étapes {#your-own-steps}

En tant que `ada`, vous pouvez ajouter d’autres workflows. « Example for master data » et « Example for studies » enregistrent deux petits fichiers JSON. Modifiez-les si vous le souhaitez, puis chargez-les dans le jeu de données avec « Add files ». Vous pouvez faire de même avec « Basic steps for a study » : retirez la validation, ou confiez le calcul à Sparlectra plutôt qu’à PowSyBl. Pour cela, il suffit de changer un seul mot dans le fichier. Le [tutoriel](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/module-tutorial.md#exchange-or-delete-a-step) (en anglais) montre les deux. Si quelque chose est faux, rien n’est enregistré, et un tableau vous montre chaque problème et l’étape concernée.

Une étape peut aussi interroger un programme que vous avez écrit. Les deux programmes fournis font chacun une centaine de lignes, et l’essentiel d’un nouveau programme tient dans une seule requête SPARQL. Le [tutoriel](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/module-tutorial.md) vous accompagne pour en construire un.

### Quand une exécution échoue {#when-a-run-fails}

Une exécution s’arrête à la première étape qui échoue, et elle vous dit pourquoi. En général, ce sont les données qui sont en cause. Un calcul de répartition ne vaut pas grand-chose si une ligne a une résistance négative.

Corrigez les données et cliquez sur « Continue ». Les étapes terminées restent terminées, et les autres utilisent vos données corrigées. « Do again » relance une étape déjà réussie, avec tout ce qui la suit. Avant que quoi que ce soit ne démarre, vous voyez la liste de ces étapes.

« Continue » garde ce que vous avez entré au début. Si vous vous êtes trompé d’autorité, prenez plutôt « Start a new run with different inputs ». Le formulaire contient encore vos anciennes valeurs, et l’étude reste la même.

« All runs » montre les exécutions de tous les jeux de données auxquels vous avez accès. Vous pouvez y annuler les vôtres. Les données des étapes déjà terminées sont conservées.

## Envoyer le réseau à quelqu’un {#send-it-to-somebody}

*Le problème : le destinataire doit savoir exactement ce que vous avez envoyé.*

Allez sur « Import and export », à la partie « Export ». Choisissez les autorités de modélisation, et dans une étude aussi l’instant, puis cliquez sur « Export ». Vous obtenez une archive avec des fichiers CIMXML pour tous les modèles du contexte. Si les données ont de nombreux instants du scénario, vous pouvez choisir une journée entière : une seule archive contient alors toutes les heures.

Certaines données ne sont destinées qu’à vos propres collègues, par exemple les noms de systèmes internes. L’exploitant du serveur peut marquer de tels profils comme internes. Un export les laisse alors de côté, et la page vous dit lesquels. Si le destinataire a le droit de recevoir ces données, sélectionnez-les pour cet envoi. L’export suivant les laissera de nouveau de côté.

Pour toutes les heures d’une étude, allez sur « Studies » et cliquez sur « Export … ». C’est à vous d’arbitrer entre taille et sûreté. Des modèles complets donnent le plus gros fichier, mais chaque heure se suffit à elle-même. Si chaque heure est la différence avec l’heure précédente, le fichier est en général le plus petit, mais il suffit d’une heure perdue pour rendre inutilisables toutes celles qui suivent. Les différences par rapport à la première heure sont un compromis : pour chaque autorité, seule cette première heure est indispensable.

Seul un export donne à un modèle modifié un nouvel identifiant et un nouveau numéro de version. Vos vingt petits commits d’avant ne regardent que vous. Si rien n’a changé, vous obtenez de nouveau les mêmes modèles, avec les mêmes identifiants.

Avec « Only differences », vous obtenez des [modèles de différence](./differences). Si vous envoyez des données à plusieurs destinataires, entrez le nom de chacun lors de l’export. Le serveur retient alors qui a quoi, et chaque fichier contient exactement ce qui manque à son destinataire. Un fichier s’est perdu en route ? Choisissez le dernier export qui est bien arrivé. Un seul fichier suffit pour remettre le destinataire à jour, et vos envois suivants s’enchaînent de nouveau. Si les données sont destinées à une autre base de données RDF, choisissez le format JSON-LD ou Jelly.

## Arrêter la démo {#stop-the-demo}

```sh
docker compose -f backup/compose.demo.yaml down
```

Vous retrouverez vos modifications au prochain démarrage. Avec l’option `--volumes`, la commande les supprime aussi.

*Source : la [documentation de cimnemom](https://github.com/arne-bdt/cimnemom/tree/main/backup/docs). Les idées de versions, de lots de modifications et de projets se trouvent aussi dans l’ENTSO-E CIM-based Network Model Management Implementation Guide, version 1.0.*
