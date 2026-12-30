---
original: "02bcc82852e1"
---

# Travailler avec cimnemom

Ce livre parle de versions, de fusions, de contextes et de résultats trop anciens. [cimnemom](https://github.com/arne-bdt/cimnemom) est le serveur qui l’accompagne, et il s’occupe de ces choses tous les jours. Cette page est une visite guidée de son interface web. Vous n’en avez pas besoin pour lire le livre.

C’est un projet jeune, qui n’est pas prêt pour un usage en production. Faites donc la visite avec des données d’exemple. L’interface est en anglais : les noms des pages et des boutons restent ici tels que vous les voyez à l’écran.

## Démarrer la démo {#start-the-demo}

Il vous faut Docker avec Compose et une copie du [dépôt](https://github.com/arne-bdt/cimnemom). Cette commande construit et démarre tout. La première fois demande de la patience.

```sh
docker compose -f compose.demo.yaml up --build --wait
```

Ouvrez `http://localhost:8080`. La démo contient le jeu de données `demo` avec Svedala et Belgovia, quelques règles et trois projets. Elle a aussi quatre utilisateurs. Le [README](https://github.com/arne-bdt/cimnemom#try-the-demo) les indique avec leur mot de passe.

| Utilisateur | Rôle | Pendant cette visite |
|---|---|---|
| `uma` | Model user (utilisatrice) | Lit |
| `mona` | Modeler (modélisatrice) | Modifie des données dans des branches, et demande une relecture |
| `max` | Model manager (responsable des modèles) | Approuve les modifications pour la branche `main` |
| `ada` | Model administrator (administratrice) | Gère les schémas, les règles, les jeux de données et les droits d’accès |

Commencez en tant que `mona`. Pour être `max` en même temps, ouvrez une fenêtre privée.

::: warning La démo et les exemples de ce livre
La démo demande de s’authentifier, et ce livre n’envoie jamais de mot de passe ni de jeton. **Utiliser mon point d’accès** ne fonctionne donc pas avec la démo. Pour [interroger votre propre réseau](./own-data), démarrez cimnemom sans authentification sur votre ordinateur.
:::

## Trouver votre chemin {#find-your-way}

Le menu regroupe les pages par type de travail. En haut de chaque page, vous choisissez le jeu de données (**Dataset**) et la version (**Version**). « Current data (main) » est la version que tous les utilisateurs partagent. Les autres versions portent les noms des projets et des modifications, avec le nom de la branche entre parenthèses. La même barre indique le fuseau horaire de toutes les heures. Le bouton « Help » explique la page et renvoie à un chapitre de ce livre.

Si vous êtes perdu, allez sur « Start ». Cette page montre combien de postes, de lignes et de charges le réseau contient, votre travail en cours, les relectures qui vous attendent, les problèmes dans les données et les dernières modifications.

## Apporter vos données {#bring-in-your-data}

*Le problème : un fichier CIMXML ne dit pas quelles valeurs sont des nombres, et les modèles dépendent les uns des autres.*

Dans la démo, cette étape est déjà faite. Pour votre propre réseau, utilisez une installation sans authentification, où vous avez tous les droits. Allez sur « Datasets and branches » pour les deux premières étapes, et sur « Import and export » pour les autres :

1. **Un jeu de données.** Entrez un nom et choisissez « Make a dataset ». C’est un conteneur qui a son propre historique.
2. **Les schémas.** Choisissez « Add schemas » et prenez les fichiers RDFS de vos profils chez [ENTSO-E](https://github.com/entsoe/CGMES-AP). Ils forment le [dictionnaire](./dictionary) : c’est là que le serveur apprend les types et les unités.
3. **Les données communes et les frontières.** Ce sont les objets que [tous les réseaux partagent](./boundaries).
4. **Les réseaux.** EQ, SSH, puis TP et SV si vous les avez. Une archive ZIP avec le tout convient très bien.

Pour les étapes 3 et 4, utilisez « Import models ». Regardez d’abord le champ « Content ». La valeur habituelle est « as the header tells » (comme l’indique l’en-tête). Un modèle de frontière CGMES 3.0 avec l’ancien en-tête `md:FullModel` peut ressembler à un réseau. Pour un tel fichier, choisissez « boundary ». Pour des données communes avec cet en-tête, choisissez « common data ».

Chaque fichier ou archive devient un **commit** : une version avec un auteur, une heure et un message. Rien n’est écrasé. La page « History » énumère tous les commits, et « Models » montre quel modèle existe pour quel instant.

**Quand pouvez-vous supprimer vos fichiers ?** La page montre l’état de chacun. Le serveur commence par lire le fichier. Le fichier est alors *readable* (lisible) : vous et vos collègues pouvez déjà travailler avec les données, pendant que le serveur les écrit encore sur son disque. Seul *saved* (enregistré) signifie que les données survivent aussi à une coupure de courant. Gardez donc vos fichiers jusque-là. Vous pouvez quitter la page entre-temps, mais attendez que le serveur ait reçu tous les fichiers.

Il arrive qu’un enregistrement échoue, par exemple si le serveur s’arrête au mauvais moment. Les données disparaissent alors de nouveau, et le fichier est *not saved* (non enregistré). La page vous dit pourquoi, et votre page « Start » vous le rappelle pendant une semaine. Renvoyez les mêmes fichiers, et le rappel disparaît. Votre archive ZIP contient-elle des fichiers incorrects ? Alors rien n’est importé, et un tableau nomme chacun d’eux avec son problème.

Que se passe-t-il si deux collègues envoient chacun une [différence](./differences), et que tous deux sont partis de la même version ? Avec la règle habituelle « le dernier fichier gagne », le travail du premier disparaît sans un mot. Ici, le serveur arrête le deuxième fichier. Choisissez « Combine the changes », et vous voyez ce que contient le fichier. « Save » réunit les deux. Vous ne devez trancher que si les deux ont modifié la même valeur.

**Un import a la priorité.** Avez-vous corrigé une ligne dans `main`, et la livraison suivante arrive sans votre correction ? Ce sont les nouvelles données qui s’appliquent, et votre correction n’est plus que dans l’historique. Le serveur ne vous avertit pas. Ne faites donc pas vos propres modifications là où arrivent les livraisons. Travaillez dans cet ordre :

1. Faites vos modifications dans une branche à part. Un [projet](#plan-the-grid-of-the-future) est le meilleur choix.
2. Importez les nouvelles données dans la branche parente, qui est en général `main`.
3. Dans le projet, choisissez « Use the newest data of the parent ». Vos modifications se placent alors par-dessus les nouvelles données. Si les deux côtés ont modifié la même valeur, c’est vous qui décidez.
4. Fusionnez le projet dans la branche parente. Maintenant, les données les plus récentes contiennent vos modifications.

Pourquoi un projet, et pas seulement une branche ? Un modèle a un instant du scénario (scenario time). Sans projet, une modification reste à l’instant des données que vous avez modifiées. Supposons que vous corrigiez l’EQ de lundi dans votre branche, et que `main` reçoive un EQ pour mardi. Après la fusion, votre correction est dans l’EQ de lundi, mais pas dans celui de mardi. Seule la mise à jour d’un projet la déplace. Il existe un [plan pour des données structurelles sans instants](https://github.com/arne-bdt/cimnemom/blob/main/docs/studies/master-data-and-scenarios.md), et cette différence disparaîtra alors.

Pas encore de données pour demain ? À la fin de la page « Models », vous pouvez copier les données d’entrée d’un instant vers un nouvel instant du scénario. Les charges d’aujourd’hui sont un bon point de départ pour demain.

## Trouver et comprendre les données {#find-and-understand-data}

*Le problème : un disjoncteur figure dans plusieurs fichiers, et aucun ne raconte toute l’histoire.*

Trois chemins mènent à un objet :

- **Search** cherche un nom, un type ou un identifiant. Pendant que vous écrivez, vous voyez les premières propositions : « line » vous donne tous les tronçons de ligne. Une étoile remplace n’importe quel texte, par exemple `T1*`. La touche `/` lance la recherche sur chaque page.
- **Data** commence par les équipements habituels et leurs nombres, puis énumère tous les types. Un type général contient ses types particuliers : « Energy consumer » a aussi les « conform loads ». Choisissez un type pour voir ses objets. « Show as a table » vous donne les colonnes que vous voulez.
- **Grid structure** (structure du réseau), une vue de « Data », va d’une région à ses postes et à leurs niveaux de tension.

Vos collègues du système cartographique ne disent pas « T1 ». Ils disent « 4711 ». Sous « Import and export », vous pouvez charger une liste de tels noms pour chaque système. La recherche trouve alors le transformateur aussi sous 4711, et sa page montre les deux noms. La liste vous en dit même davantage : un nom sans objet révèle un écart entre les deux systèmes.

La page d’un objet réunit à nouveau les [profils](./profiles). Le premier tableau, en général « Core Equipment », vient du profil qui crée l’objet, et les autres ajoutent des valeurs. Un mot-clé comme EQ ou SSH figure à côté de chaque valeur. Les noms soulignés en pointillé ont une description tirée du schéma. À la fin, vous voyez quels objets font référence à celui-ci.

« Diagrams and map » montre les mêmes objets en image, si les données contiennent [DL ou GL](./exchange#a-drawing-and-a-map). Avec « Make a diagram », vous en obtenez un nouveau à partir des raccordements dans les données.

## Modifier et enregistrer {#change-and-save}

*Le problème : une modification à moitié terminée ne doit pas gêner les autres.*

Ouvrez une ligne en tant que `mona` et choisissez « Edit ». Vous travaillez maintenant dans une copie privée. Modifiez la résistance et choisissez « Add to your changes ». L’ancienne valeur reste visible à côté de la nouvelle. Si la nouvelle est très différente, elle est signalée. Une virgule mal placée, c’est une erreur que tout le monde fait une fois. Modifiez autant d’objets qu’il vous en faut. Pour beaucoup de modifications identiques, « Edit the table » est plus rapide. Pour des centaines d’objets, [utilisez un tableur](#work-with-a-spreadsheet).

Quelque chose n’existe pas encore ? Pendant que vous modifiez, la page d’un poste a la liste « Add a part ». Choisissez ce qu’il vous faut, par exemple un niveau de tension. Le nouvel objet est alors déjà rattaché à son poste.

L’en-tête de l’écran montre maintenant « Your changes » (vos modifications) avec leur nombre, sur chaque page. Si vous êtes authentifié, vous les retrouvez aussi dans un autre navigateur. Cliquez sur ce lien quand vous êtes prêt. La page « Your changes » montre chaque objet modifié. Vous pouvez annuler chacune des modifications, ou choisir « Discard … » pour les abandonner toutes. Quand vous êtes satisfait, écrivez un message et choisissez « Save ». Toutes les modifications ensemble deviennent un seul commit.

Seul un « model manager » peut modifier `main`. Les modifications de `mona` vont donc dans une nouvelle branche, et la page lui propose un nom. Une [branche](./parallel-plans#do-it-every-day) est une suite de versions qui porte un nom, à côté de `main`.

Et si quelqu’un a modifié la même valeur avant votre enregistrement ? Le serveur n’enregistre rien et montre les deux côtés. Vous choisissez la bonne valeur. C’est la [fusion à 3 points](./parallel-plans#put-the-changes-together), avec une personne pour la partie difficile.

Avez-vous fait une erreur dans une étape ? Avant l’enregistrement, la page « History » montre chaque étape, et vous pouvez y annuler complètement les plus récentes. Un commit enregistré reste dans l’historique, car d’autres utilisateurs travaillent peut-être avec lui. Choisissez « Undo » à côté de lui : la page montre d’abord ce que l’annulation change, puis crée un nouveau commit avec les modifications inverses. Si un commit ultérieur a modifié la même valeur, vous décidez quelle valeur est la bonne.

## Travailler avec un tableur {#work-with-a-spreadsheet}

*Le problème : deux cents nouvelles charges sont dans une liste, et personne ne veut remplir deux cents formulaires.*

Ouvrez un type sous « Data » et choisissez « Show as a table ». Le groupe « CSV file » relie ce tableau à votre tableur :

1. Choisissez « Export as CSV ». Il n’y a pas encore d’objets de ce type ? Prenez alors « Empty CSV file » : ce fichier vide a toutes les colonnes que le schéma connaît.
2. Modifiez le fichier dans votre tableur.
3. Choisissez « Edit the table », puis « Import a CSV file ».

C’est ce que vous écrivez dans le fichier qui détermine ce qui se passe :

| Vous voulez | Écrivez |
|---|---|
| Modifier une valeur | La nouvelle valeur dans sa cellule |
| Supprimer une valeur | Rien : videz la cellule |
| Ajouter un objet | Une nouvelle ligne avec un `Identifier` vide |
| Supprimer un objet | `delete` dans la colonne `Action` |

Une ligne que vous retirez du fichier ne supprime rien. Vous pouvez donc ne garder que les dix lignes qui vous intéressent.

Une nouvelle charge doit appartenir à un niveau de tension. Vous pouvez écrire le nom du niveau au lieu de son identifiant, si un seul niveau porte ce nom. Les colonnes qui commencent par « Name of » ne servent qu’à faciliter la lecture. L’import les ignore.

Votre tableur écrit-il `0,5` et non `0.5` ? Choisissez « Decimal comma » (virgule décimale) avant l’export et avant l’import. La page refuse alors un nombre comme `1.500`. Est-ce un et demi, ou mille cinq cents ? Une supposition serait fausse une fois sur deux.

Avant que quoi que ce soit ne change, vous voyez un aperçu : combien d’objets sont nouveaux, modifiés, supprimés ou identiques, et chaque modification dans un tableau. Si une cellule est fausse, rien n’est importé, et la page indique sa ligne et sa colonne. « Add to your changes » met le tout dans votre copie privée, en une seule étape.

Soyez prudent avec un fichier qui contient de nouvelles lignes. Si vous l’importez une deuxième fois, vous obtenez les mêmes charges en double. La page vous avertit. Pour modifier plus tard les nouvelles charges, exportez de nouveau le tableau : elles ont maintenant des identifiants.

## Valider {#validate}

*Le problème : une valeur peut avoir le bon type et n’avoir aucun sens.*

Allez sur « Validation », choisissez un jeu de règles, puis « Validate the data ». Un **jeu de règles** (rule set) est un groupe de [shapes SHACL](./validate-the-breakers) pour une tâche. Le rapport regroupe les résultats, et chacun mène à son objet.

La démo contient quelques règles d’exemple. L’une d’elles dit qu’une limite de courte durée ne doit pas être inférieure à la limite permanente. Vous connaissez ce problème depuis [Les nombres qui mentent](./numbers#is-the-line-overloaded).

Sur la page « Rules », un « model administrator » ajoute les shapes d’ENTSO-E ou d’autres. C’est aussi là que vous choisissez quand un jeu de règles s’exécute. Il peut s’exécuter en arrière-plan, ou bloquer une action s’il trouve une erreur.

Un rapport sans résultats ne signifie pas que le réseau est correct. Il signifie que [ces règles](./validity) n’ont rien trouvé.

## Les seuils de qualité {#quality-gates}

*Le problème : « Le réseau est-il assez bon ? » Assez bon pour quoi ?*

Un réseau sans données de court-circuit est inutilisable pour une étude de protection, et pourtant parfait pour un calcul de répartition. Une seule réponse pour tous les usages ne suffit donc pas. Un **seuil de qualité** (quality gate) répond à la question pour un seul usage. C’est un jeu de règles qui porte une marque, par exemple « Ready for power flow » (prêt pour le calcul de répartition).

Les pages « Start », « Validation », « Your changes », « Review » et la page d’un commit montrent chaque seuil avec l’une de ces réponses :

| État | Ce qu’il vous dit |
|---|---|
| ✔ Passed (franchi) | Les règles de ce seuil n’ont rien trouvé de bloquant. La page dit aussi combien d’ensembles de shapes ont été exécutés, et combien de règles sont désactivées. |
| ✖ Not passed (non franchi) | Une règle a trouvé un problème, une règle a produit une erreur, ou des données nécessaires manquent. C’est aussi le cas d’un modèle de frontière auquel votre EQ fait référence et que personne n’a importé. |
| ▲ Out of date (périmé) | Il y a un rapport, mais les données ou les règles ont changé depuis. |
| ○ Not examined (non contrôlé) | Personne n’a validé ces données, ou il n’y a pas de règles pour elles. |
| … Running (en cours) | Attendez un instant. |
| – You cannot read all data of this gate (vous ne pouvez pas lire toutes les données de ce seuil) | Certaines données vous sont cachées. Personne ne peut donc vous promettre que tout va bien. |

« Validate » contrôle tous les seuils qui n’ont pas de réponse à jour. Votre jeu de données contient-il plusieurs réseaux ? Chaque réseau a alors sa propre ligne. Contient-il de nombreux instants ? Sur la page « Validation », ouvrez « All authorities and times » pour les voir tous.

### Créer un seuil {#make-a-gate}

Il vous faut pour cela le droit « Rules ». Un « model administrator » l’a toujours, et peut le donner à votre rôle sur la page « Permissions ». Allez sur « Rules ». Sous les jeux de règles, il y a deux ébauches : une pour un calcul de répartition et une pour un court-circuit. Une ébauche choisit les shapes de votre jeu de données d’après leurs profils. Elle ne sait rien de votre travail, et elle ne fait rien tant que vous ne l’avez pas enregistrée. Examinez-la comme la proposition d’un nouveau collègue.

Au début, un seuil issu d’une ébauche vous attend : il n’a une nouvelle réponse que lorsque quelqu’un choisit « Validate ». Voulez-vous voir la réponse après chaque modification ? Ouvrez les réglages du seuil, et mettez « Each commit on a branch » sur « in the background » (en arrière-plan). Le serveur fait alors le travail pendant que vous continuez.

Si le jeu de données n’a pas de shapes pour les profils nécessaires, la page vous dit lesquelles manquent. Les quelques règles de la démo en sont un exemple. Ajoutez d’abord les shapes d’ENTSO-E.

### Quand une règle est trop stricte {#when-a-rule-is-too-strict}

Les règles publiées sont faites pour tout le monde. Parfois, l’une d’elles vous bloque pour une raison qui ne vous concerne pas. Ne modifiez pas le fichier. Donnez à la règle une **gravité propre** (own severity) dans votre seuil :

- Pour une seule règle, ouvrez un rapport. À côté de chaque groupe de résultats, il y a un champ avec la gravité. Choisissez-en une autre, écrivez pourquoi, et enregistrez.
- Pour de nombreuses règles, ouvrez le jeu de règles sur la page « Rules ». Filtrez la liste, sélectionnez les règles, et fixez la gravité pour toutes.

« Warning » (avertissement) et « Info » gardent les résultats visibles, mais ils n’arrêtent rien si le seuil ne tient compte que des violations. « Off » (désactivé) va plus loin : le serveur ne regarde même pas. Un problème reste alors inconnu. C’est pourquoi le seuil dit toujours combien de règles sont désactivées, et le rapport les nomme.

Vous devez donner une raison, et chaque rapport la montre à côté de la gravité publiée, avec votre nom. Dans deux ans, quelqu’un demandera pourquoi cette règle ne compte pas. Ce quelqu’un pourrait bien être vous.

Vous faut-il une variante plus stricte et une autre plus souple ? « Copy » crée un deuxième seuil avec les mêmes gravités.

## Demander à une deuxième personne {#ask-a-second-person}

*Le problème : personne ne trouve ses propres erreurs.*

Après avoir enregistré dans sa nouvelle branche, `mona` voit la page « Review » (relecture). Elle énumère toutes les modifications de la branche. Le titre est déjà là, repris de son message. Elle choisit « Ask for a review ». Cela crée un **lot de modifications** (change set) : une proposition avec un état et un historique de commentaires.

C’est maintenant au tour de `max`. Le lot de modifications attend sur sa page « Start ». Il lit les modifications et a deux possibilités :

- « Approve and merge » (approuver et fusionner) amène les modifications dans `main`.
- « Reject » (refuser) les renvoie. Il faut alors un commentaire avec la raison.

Si `mona` modifie sa branche entre-temps, la page le dit. Personne n’approuve quelque chose qu’il n’a pas vu.

## Planifier le réseau de demain {#plan-the-grid-of-the-future}

*Le problème : un nouveau poste sera prêt dans trois ans. Ses données doivent exister maintenant, mais pas dans le réseau d’aujourd’hui.*

Un **projet** est un plan avec une date cible et sa propre branche. Allez sur « Projects » et regardez la frise chronologique de la démo. Le tableau compare chaque projet avec les autres données. Voici deux de ses colonnes :

- « Parent » : quelqu’un a-t-il modifié les mêmes données dans `main` ?
- « Other projects » : deux plans modifient-ils les mêmes objets ? Dans la démo, deux projets donnent des noms différents au poste Alfavik. Ouvrez l’un des deux : la page dit qui doit se mettre d’accord, et comment vous pouvez résoudre le conflit.

Choisissez « New project » pour créer votre propre plan. Il reçoit une nouvelle branche, ou vous choisissez une branche qui contient déjà vos modifications. « Open the data of the project » mène à sa branche, et là, vous modifiez comme d’habitude. Si `main` reçoit un modèle plus récent, utilisez « Use the newest data of the parent ». Un « model manager » choisit « Agree to the project » pour donner son accord, et le fusionne plus tard, quand le plan devient réalité.

Et à quoi ressemble le réseau à une date donnée ? Entrez une date sous « Future grid » et choisissez « Calculate ». Le serveur ajoute à `main` tous les projets approuvés jusqu’à cette date. Vous pouvez aussi inclure les projets qui sont seulement prévus. Le résultat est un réseau que vous pouvez ouvrir et valider, mais rien ne change dans `main`. La page nomme aussi chaque projet qui n’a pas pu être intégré, avec la raison.

Le serveur supprime ce réseau au bout d’un certain temps. S’il vous le faut plus longtemps, utilisez « Keep this grid » : il reçoit sa propre branche et son propre instant du scénario. Vous pouvez alors le calculer et l’envoyer à quelqu’un, comme n’importe quel autre modèle.

## Relier le réseau aux séries temporelles {#connect-the-grid-with-time-series}

*Le problème : la prévision l’appelle `PLAN.NORTH.P`, le réseau l’appelle G1, et un seul collègue sait que les deux vont ensemble.*

Les programmes, les prévisions et les mesures sont en général dans une autre base de données. Leurs séries ont leurs propres noms. Une **mise en correspondance** (mapping) note quelle série appartient à quelle valeur du réseau. Dans cimnemom, ce sont des données normales, avec le mot-clé `TSM`. Vous la modifiez, la faites relire et consultez son historique comme pour une ligne ou une charge.

Un « model administrator » prépare cela une fois pour toutes. Sur la page « Datasets and branches », il y a une ligne pour `TSM` sous « Profiles from cimnemom ». Un bouton ajoute le profil et ses règles. Le menu contient ensuite la page « Time series ».

Une mise en correspondance a trois types d’objets :

| Objet | Ce qu’il dit | Exemple |
|---|---|---|
| Provider (fournisseur) | Quel système possède la série | `PLANS`, dans le groupe `forecast` |
| Series (série) | Le nom exact dans ce système | `PLAN.NORTH.P` |
| Target (cible) | Quelle propriété de quel objet reçoit la valeur | La puissance active de G1 |

Une cible peut prendre une partie d’une série. Si un programme vaut pour une centrale avec deux machines identiques, chaque machine reçoit la part 0,5. Le facteur change l’unité ou le signe. Un programme qui compte la production en nombres positifs a besoin du facteur −1, car dans CIM [la production est négative](./numbers#the-sign-is-a-direction).

La page « Time series » pose ensuite les questions utiles. Qu’est-ce qui est faux ? Une série avec des parts de 0,5 et 0,4 perd un dixième de sa puissance. Qu’est-ce qui manque ? Pour chaque type, vous voyez combien d’objets ont une série, et quelle puissance n’en a pas. Choisissez une ligne, et le plus grand trou est en haut. « Connect » ouvre une nouvelle cible pour lui.

Il y a une deuxième façon : le formulaire d’une charge ou d’une machine a la section « Values from series ». Une nouvelle machine et son programme entrent ainsi ensemble dans le réseau, en un seul commit.

Un objet sans série n’est pas toujours une erreur. Mais une machine de 500 MW que personne n’a programmée mérite une question.

::: info Pas encore complet
cimnemom ne lit pas encore les valeurs dans l’autre base de données. Aujourd’hui, la mise en correspondance est une documentation qu’un ordinateur peut contrôler.
:::

## Essayer quelque chose sans risque {#try-something-without-a-risk}

*Le problème : les questions du type « et si » demandent beaucoup de modifications que personne ne veut garder.*

Une **étude** (study) est une copie séparée des données pour une période. C’est un jeu de données à part entière. Allez sur « Studies », entrez un nom, un début et une fin, et choisissez « Make the study ». Vous pouvez la limiter à certaines autorités, et vous pouvez laisser des profils de côté.

Modifiez ce que vous voulez. L’étude n’a aucun effet sur sa source, et de nouvelles données dans la source n’ont aucun effet sur l’étude. « Compare » montre ce que vous avez modifié depuis le début, ou ce qui est différent dans une deuxième étude. Sur la page « Compare », vous trouvez cela sous « Studies ».

Si vous supprimez un objet dans une étude, ses valeurs disparaissent aussi à tous les autres instants, par exemple sa puissance à chaque heure. Avant que vous choisissiez « Delete », la page montre combien de valeurs et d’instants cela concerne. Un seul « Undo » ramène le tout. Les résultats des calculs restent, y compris ceux de l’instant choisi, mais le serveur sait qu’ils sont périmés. Refaites le calcul pour en obtenir de nouveaux.

Alors, qu’utiliser dans quel cas ?

| Vous voulez | Utilisez |
|---|---|
| Corriger ou modifier le réseau d’aujourd’hui | Une branche et une relecture |
| Préparer une modification pour une date ultérieure | Un projet |
| Essayer d’autres hypothèses pour un jour ou une semaine | Une étude |

## Voir quelles versions vont ensemble {#see-which-versions-belong-together}

*Le problème : « prendre le fichier le plus récent de chaque profil » [donne une image fausse](./model-header#the-result-that-is-too-old).*

Un jeu de données peut contenir de nombreux réseaux, de nombreuses heures et de nombreuses versions. Le **contexte** est la partie qui vaut pour vous en ce moment. La barre en haut de chaque page de données montre les autorités et l’instant du scénario, et vous pouvez les y changer. Le serveur fait alors ceci :

1. Il prend les données d’entrée les plus récentes pour cet instant, par exemple EQ et SSH.
2. Il suit leurs liens vers les autres modèles dont elles ont besoin, comme le modèle de frontière.
3. Il n’ajoute un résultat, comme TP ou SV, que s’il a été établi exactement à partir de ces données d’entrée.

Si vous modifiez une charge, l’ancien SV disparaît du contexte. Ce n’est pas une erreur. C’est une tension pour un [état que plus personne ne suppose](./power-flow#a-result-has-an-expiry-date). La page vous avertit alors : « The data is not complete. » (Les données ne sont pas complètes.) Le lien « Show the reasons » ouvre la page « Context ». Elle montre les modèles choisis, ceux qui ont été écartés, ceux qui manquent, et pourquoi.

Voulez-vous voir l’ancien résultat avec ses anciennes données d’entrée ? Choisissez-y « Start from the newest SV ». Le serveur part alors du résultat et prend exactement les versions que celui-ci a utilisées.

## Faire un calcul de répartition {#calculate-a-power-flow}

*Le problème : les données ont changé, et le résultat ne correspond plus.*

Allez sur « Calculations ». Choisissez un réseau et un instant, et regardez les paramètres. Les valeurs habituelles sont un bon début. Choisissez ensuite « Calculate the power flow ». Le calcul s’exécute dans un programme séparé, un **module**. cimnemom est livré avec un module pour PowSyBl, une bibliothèque open source pour les calculs de réseau. L’exploitant du serveur peut ajouter un deuxième module pour [Sparlectra](https://github.com/Welthulk/Sparlectra.jl). Vous pouvez alors calculer le même réseau avec les deux et comparer les résultats.

Si le calcul a [convergé](./power-flow#did-it-converge), vous lisez : « The power flow has a solution. » (Le calcul de répartition a une solution.) Les grands nombres en dessous répondent à la question suivante : le réseau est-il en sécurité ? Le tableau « Violated limits » (limites dépassées) nomme ensuite chaque ligne trop chargée, et chaque tension en dehors de ses limites.

Choisissez « Show » dans une ligne du tableau, et vous voyez l’objet sur un schéma, avec des couleurs pour le taux de charge. Vos données n’ont pas de schéma de ce poste ? La page en dessine alors un à partir des données.

Au début, vous êtes seul à voir le résultat.

- « Open the result » le montre avec toutes les pages habituelles.
- « Adopt it into … » (le reprendre dans…) l’amène dans vos modifications, dans votre branche ou dans une nouvelle branche.
- « Discard » l’oublie.

La durée, les paramètres et d’autres nombres sont sous « Details ».

Pour examiner la [perte d’éléments isolés](./power-flow#what-if-a-line-fails), choisissez « Outages (N-1) » comme calcul. Le résultat est une liste d’aléas, les plus graves en premier. Il ne modifie aucune donnée. Pendant que le module travaille, une barre montre combien d’aléas sont terminés.

S’il n’y a pas de solution, la page montre la raison. Si les données ont de nombreux instants du scénario, un seul calcul peut en couvrir quelques-uns ou tous. Un échec n’arrête pas les autres instants.

Après un calcul de répartition sur de nombreux instants, une deuxième question se pose : pendant combien de temps ? Une courbe montre le taux de charge le plus élevé à chaque instant. En dessous, chaque objet dont une limite est dépassée a des barres du début à la fin du problème, avec la pire valeur. Le tableau des instants commence par le pire, et non par minuit. Cliquez sur la courbe, ou déplacez-vous avec les touches fléchées, et ouvrez le réseau à cet instant.

Un avertissement. Si un instant a plus de 50 problèmes, seuls les plus grands sont dans la liste. La page dit alors que les barres ne sont pas complètes.

Et qu’est-ce qui est *près* de sa limite ? Un objet sans barre peut quand même être à 99 %. Sous les barres, « Highest loadings » énumère les équipements à partir du plus chargé, y compris en dessous de 100 %. « Voltages » et les pertes s’y trouvent aussi. Vous n’avez pas besoin de votre propre calcul pour cela : la page « Loadings and voltages » lit les mêmes valeurs dans les données, même si les résultats sont arrivés dans le fichier de quelqu’un d’autre. Pas de résultat pour un instant, ou seulement un ancien ? La page vous dit de quels instants il s’agit. « Aucune limite dépassée » et « aucun résultat » sont deux choses très différentes. Pour la même raison, la page compte les objets qu’elle n’a pas pu comparer, par exemple une ligne sans flux dans le fichier.

Une journée entière demande un certain temps, et vous n’êtes pas obligé d’attendre sur cette page. L’onglet « Your calculations » énumère tout ce que vous avez lancé, dans tous les jeux de données : ce qui attend, ce qui tourne, ce qui a échoué et pourquoi. Vous pouvez aussi y arrêter un calcul, par exemple parce que vous avez choisi le mauvais jour.

### Un deuxième transformateur serait-il utile ? {#would-a-second-transformer-help}

Dans la démo, le tableau nomme le transformateur CT31_T401 de Svedala, à plus de 100 % de sa limite. Ouvrez-le, choisissez « Make a copy », et entrez un nom. La page énumère ce qui en fait partie : deux bornes, deux extrémités, deux ensembles de limites. Tous reçoivent de nouveaux identifiants, et la copie a les mêmes raccordements. C’est ce que veut dire « en parallèle » dans les données. Refaites le calcul : la surcharge a disparu.

Tout cela se passe dans votre propre copie des données. Si l’idée est bonne, enregistrez-la dans une nouvelle branche. Créez ensuite un [projet](#plan-the-grid-of-the-future) avec cette branche. Sinon, abandonnez-la.

### Où y a-t-il de la place pour un parc solaire ? {#where-is-space-for-a-solar-park}

Quelqu’un veut raccorder 20 MW. Où le réseau peut-il les accueillir ? Choisissez « Capacity for connections » comme calcul, et « GENERATION » comme nouveau raccordement. Le module essaie chaque niveau de tension : il ajoute de la puissance jusqu’à ce que la première ligne, le premier transformateur ou la première tension sorte de ses limites. Le tableau montre la capacité libre en mégawatts, et ce qui la limite.

En général, c’est une ligne, un transformateur ou une tension. « Also without the connection » (même sans le raccordement) signifie que la limite est déjà dépassée aujourd’hui, et que votre parc aggrave la situation. Il peut y avoir d’autres raisons :

- **Les alternateurs n’ont plus de réserve.** Quelqu’un doit fournir la puissance d’une nouvelle charge. Si tous les alternateurs sont à leur maximum, ce n’est pas l’endroit lui-même qui pose problème.
- **Pas de solution avec plus de puissance.** Le calcul ne trouve aucun état du réseau avec plus de puissance. Regardez les tensions près de cet endroit.
- **La plus grande puissance examinée.** La recherche s’est terminée à la valeur que vous avez entrée. L’endroit peut accueillir cette puissance, et peut-être davantage.

Un réseau sans limites dans ses données donne toujours la plus grande puissance examinée. Ce n’est pas une bonne nouvelle, ce sont des données manquantes. Les nombres ne sont pas non plus exacts au mégawatt près : la recherche s’arrête quand elle est à 2 % près.

Lisez ces nombres avec prudence. Chacun suppose que personne d’autre ne raccorde quoi que ce soit. Deux parcs qui passent chacun séparément ne passent peut-être pas ensemble. Et tous les éléments sont en service : quand [une ligne a déclenché](./power-flow#what-if-a-line-fails), il y a moins de place.

### Qu’est-ce qui a changé depuis l’heure précédente ? {#what-changed-since-the-last-hour}

Le calcul d’hier avait une solution, et celui d’aujourd’hui n’en a pas. Allez sur « Compare » et choisissez les deux instants sous « Versions and times ». Le premier tableau nomme chaque propriété qui est différente : la puissance active de 73 charges, par exemple, avec une somme de +2 084 MW. Choisissez cette ligne, et les plus grands écarts sont en haut. C’est en général là que la recherche s’arrête.

La même page compare deux versions, ou les résultats de deux calculs. Changez un paramètre, refaites le calcul, et choisissez « Compare the result ».

### D’où viennent les nombres {#where-the-numbers-come-from}

L’historique garde le module, sa version, les paramètres que vous avez changés et la version des données d’entrée. L’année prochaine, vous pourrez donc encore dire d’où viennent les nombres.

## Confier la routine à un workflow {#let-a-workflow-do-the-routine}

*Le problème : copier, valider, calculer. Chaque matin les trois mêmes étapes, et on en oublie toujours une.*

Un **workflow** (flux de travail) est une liste d’étapes que le serveur exécute pour vous. Vous le lancez et vous fermez le navigateur. Le serveur continue, même après un redémarrage. Il se trouve sur la page « Workflows ».

Il y en a deux types, parce que les deux types de données sont différents :

| Données | Ce que leurs workflows peuvent faire |
|---|---|
| Données structurelles : le réseau, sans rattachement à un jour précis | Les valider, sur `main` ou sur la branche d’un projet |
| Une étude : une copie pour une période | Créer la copie, la valider, et faire des calculs de répartition, des analyses des aléas (N-1) ou des calculs de capacité libre |

Vous ne voyez que les workflows qui conviennent à votre jeu de données. Personne ne peut donc faire par mégarde un calcul de répartition avec des données structurelles. Elles ne contiennent aucune charge qui corresponde à un instant.

Un nouveau jeu de données n’a pas de workflows. Dans la démo, laissez `ada` ouvrir la page et choisir « Example for master data » et « Example for studies ». Son navigateur enregistre deux petits fichiers JSON. « Add definitions » les ramène dans le jeu de données. Modifiez-les avant, si vous le souhaitez. Si quelque chose est faux, rien n’est enregistré, et un tableau nomme chaque problème avec son étape.

Connectez-vous maintenant en tant que `mona` et créez une étude. Le formulaire a un nouveau champ « After the copy » (après la copie), et le workflow est déjà sélectionné. Choisissez l’autorité du résultat, puis « Make the study ». Vous arrivez sur la page de l’**exécution** (run), qui suit ce passage du workflow. Chaque étape vous dit ce qu’elle fait, combien de temps il lui faut et ce qu’elle a trouvé, avec un lien vers son commit, ses rapports ou son calcul. Tant que l’exécution n’est pas terminée, chaque page de l’étude vous rappelle que les données peuvent encore changer.

### Quand une exécution échoue {#when-a-run-fails}

Une exécution s’arrête à la première étape qui échoue, et elle vous dit pourquoi. En général, ce sont les données qui sont en cause. Un calcul de répartition ne vaut pas grand-chose si une ligne a une résistance négative.

Corrigez les données et choisissez « Continue ». Les étapes terminées restent terminées, et les autres utilisent vos données corrigées. Voulez-vous répéter une étape qui a réussi ? « Do again » la relance, avec tout ce qui la suit. Avant que quoi que ce soit ne démarre, vous voyez la liste de ces étapes.

« Continue » garde ce que vous avez entré au début. Si vous avez choisi la mauvaise autorité, prenez plutôt « Start a new run with different inputs ». Le formulaire contient encore vos anciennes valeurs, et l’étude reste la même.

« All runs » montre les exécutions de tous les jeux de données que vous pouvez voir. Vous pouvez y annuler vos propres exécutions. Les données des étapes terminées restent.

## L’envoyer à quelqu’un {#send-it-to-somebody}

*Le problème : le destinataire doit savoir exactement ce que vous avez envoyé.*

Allez sur « Import and export » et regardez « Export ». Choisissez les autorités et l’instant, puis « Export models ». Vous obtenez une archive avec des fichiers CIMXML pour tous les modèles du contexte. Si les données ont de nombreux instants du scénario, vous pouvez choisir une journée entière : une seule archive contient alors toutes les heures.

Certaines données ne sont destinées qu’à vos propres collègues, par exemple les noms de systèmes internes. L’exploitant du serveur peut marquer de tels profils comme internes. Un export les laisse alors de côté, et la page les nomme. Le destinataire a-t-il le droit de recevoir ces données ? Sélectionnez-les alors pour ce fichier. L’export suivant les laisse de nouveau de côté.

Pour toutes les heures d’une étude, allez sur « Studies » et choisissez « Export … ». C’est vous qui arbitrez entre taille et sûreté. Des modèles complets donnent le plus gros fichier, mais chaque heure fonctionne sans les autres. Si chaque heure est la différence avec l’heure précédente, le fichier est en général le plus petit, mais une heure perdue rend inutilisables toutes celles qui suivent. Les différences par rapport à la première heure se situent entre les deux : seule la première heure de chaque autorité ne doit pas se perdre.

Seul un export donne à un modèle modifié un nouvel identifiant et un nouveau numéro de version. Vos vingt petits commits d’avant ne regardent que vous. Si rien n’a changé, vous obtenez de nouveau les mêmes modèles, avec les mêmes identifiants.

Avec « Only the differences from an earlier version », vous obtenez des [modèles de différence](./differences). Envoyez-vous des données à plusieurs endroits ? Entrez le nom du destinataire à chaque export. Le serveur retient alors qui a quoi, et un fichier contient exactement ce que ce destinataire n’a pas. Un fichier s’est-il perdu en route ? Choisissez alors le dernier export qui est arrivé. Un seul fichier amène le destinataire à la version la plus récente, et tout ce que vous envoyez ensuite s’enchaîne de nouveau. Si vous préférez une autre base de données RDF, choisissez JSON-LD ou Jelly comme format.

## Arrêter la démo {#stop-the-demo}

```sh
docker compose -f compose.demo.yaml down
```

Vos modifications restent pour le prochain démarrage. Avec l’option `--volumes`, la commande les supprime aussi.

*Source : la [documentation de cimnemom](https://github.com/arne-bdt/cimnemom/tree/main/docs). Les idées de versions, de lots de modifications et de projets se trouvent aussi dans l’ENTSO-E CIM-based Network Model Management Implementation Guide, version 1.0.*
