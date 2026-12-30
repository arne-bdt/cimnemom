---
original: "27b4687be303"
---

# Que veut dire « valide » ?

« Le fichier est valide. » Une phrase rassurante, jusqu’à ce que vous demandiez : valide par rapport à quoi ?

Pensez à une lettre. Son orthographe peut être correcte, sa grammaire aussi, le message peut avoir un sens, et ce peut être quand même un mensonge. Il en va de même des modèles de réseau. Montons l’échelle, barreau par barreau.

Svedala est trop bien fait pour cette page. Nous avons donc pris Hammarvattnet et nous l’avons cassé. **Les erreurs dans Hammarvattnet sont de nous**, et ne font pas partie des données d’ENTSO-E.

## Étape 1 : les valeurs sont-elles là ? {#step-1-are-the-values-there}

Chaque valeur obligatoire est-elle présente ? Y a-t-il un nombre là où il en faut un ? ENTSO-E publie de telles règles pour chaque profil.

<cim-example src="required-values.ttl"></cim-example>

Un disjoncteur n’a pas de position normale. Un autre dit « closed » (fermé) là où le profil attend vrai ou faux. Une personne comprend. Un programme ne comprend pas, et c’est tout l’intérêt d’une norme.

## Étape 2 : les pièces s’emboîtent-elles ? {#step-2-do-the-pieces-fit}

Regardons maintenant les raccordements. Un disjoncteur a-t-il deux côtés ? Chaque borne mène-t-elle à un nœud qui existe ?

<cim-example src="connections.ttl"></cim-example>

Le deuxième résultat demande de la prudence. Le nœud n’est pas dans *ces* données. S’il est dans le modèle de frontière, tout va bien, et nous avons simplement validé trop peu de données. Chaque fois qu’une référence passe d’un profil à l’autre, décidez d’abord quels graphes doivent participer au contrôle.

## La frontière aussi a besoin d’un contrôle {#the-border-needs-a-check-too}

Un [modèle de frontière](./boundaries) est un modèle comme les autres. Ce contrôle utilise les données réelles, non modifiées. Chaque point a-t-il un nœud et une frontière ? Les deux côtés d’une frontière sont-ils différents ?

<cim-example src="boundary-rules.ttl"></cim-example>

Tous les points sont complets. Mais une frontière a le code de pays `EH` des deux côtés, alors que son nom dit Espheim et Svedala. C’est une petite étourderie dans les données de test publiées. Aucun calcul n’a besoin de ce code, aucun calcul ne se plaint donc.

La liste des graphes sous l’exemple ne contient que les modèles de frontière. Pour chercher des nœuds manquants dans l’équipement, comme à l’étape 2, mettez-y l’équipement *et* les modèles de frontière.

## Étape 3 : est-ce possible ? {#step-3-can-this-be-true}

Le modèle est complet et raccordé. Est-il aussi raisonnable ?

<cim-example src="plausible-values.ttl"></cim-example>

La règle vient du vocabulaire CGMES : l’extrémité 1 d’un transformateur a la tension la plus élevée. Nous avons interverti les deux tensions de notre transformateur, la règle détecte donc l’erreur.

Cette règle ne ressemble pas aux autres. Les mots simples de SHACL regardent une valeur à la fois, et ici nous comparons les valeurs de deux objets. La règle contient donc une requête SPARQL. Lisez-la ainsi :

- `sh:sparql` dit : la règle est une requête. Le texte de la requête suit `sh:select`.
- `$this` est l’objet que la règle contrôle en ce moment. `sh:targetClass` les fournit tous, l’un après l’autre.
- **Chaque ligne du résultat est une erreur.** La requête décrit donc le cas incorrect, et non le cas correct. Aucune ligne signifie que tout est bon.
- La requête est un texte à part entière, elle a donc ses propres lignes `PREFIX`. Les règles publiées utilisent souvent `sh:prefixes` pour cela. Beaucoup d’entre elles renvoient aussi `?value`, et le rapport montre alors cette valeur.

Et maintenant une règle à nous, pour le vrai Svedala. La réactance d’une ligne aérienne est en général nettement inférieure à 1 ohm par kilomètre. Les [dix mètres de la ligne CL13](./dictionary#values-and-their-units) ont-ils un sens ?

<cim-example src="line-length.ttl"></cim-example>

Non, et CL13 n’est pas seule : 90 lignes sur 97 enfreignent la règle. Toutes les lignes à l’intérieur de Svedala ont une longueur de 0,01 km. Seules les sept lignes vers les voisins ont une vraie longueur. Ce 0,01 doit être une valeur de remplissage. Le calcul de répartition n’a pas besoin de la longueur, personne ne l’a donc remarqué ni ne s’en est soucié. Mais un programme qui calcule le coût d’une ligne à partir de cette valeur aura des ennuis.

La règle n’est qu’un avertissement. SHACL connaît trois niveaux : `sh:Violation`, `sh:Warning` et `sh:Info`. La première colonne du tableau montre le niveau. Servez-vous des niveaux. Si tout est une erreur, plus personne ne lit.

## Étape 4 : est-ce que cela se calcule ? {#step-4-does-it-calculate}

Un modèle peut respecter toutes les shapes, et le calcul de répartition ne trouve quand même pas de solution. Ou il en trouve une avec 40 kV dans un réseau 135 kV. Aucune shape ne remplace le calcul.

Pour son processus de modèle de réseau commun, ENTSO-E range toutes ces questions en huit niveaux. Les règles de ce document valent pour CGMES 2.4, mais l’ordre a un sens pour chaque version :

| Niveau | Question |
|---|---|
| 1 | Le nom du fichier est-il correct ? |
| 2 | La syntaxe et l’en-tête sont-ils corrects ? |
| 3 | Chaque fichier, pris seul, est-il correct ? |
| 4 | Peut-on assembler les fichiers ? |
| 5 | Les profils concordent-ils entre eux ? |
| 6 | Les valeurs sont-elles vraisemblables ? |
| 7 | Les voisins concordent-ils entre eux ? |
| 8 | Le calcul de répartition converge-t-il, et le résultat est-il vraisemblable ? |

Cet ordre fait gagner du temps. Personne n’a besoin d’un calcul de répartition pour un fichier sans en-tête.

## La règle qui ne voit rien {#the-rule-that-sees-nothing}

Cette shape demande à chaque `cim:Switch` sa position normale. Nous savons qu’un disjoncteur n’en a pas. Exécutez-la :

<cim-example src="switch-shape.ttl"></cim-example>

Aucun résultat, et c’est faux. Vous connaissez ce piège depuis la page sur les [classes](./classes) : rien dans les données ne dit qu’un disjoncteur est un organe de coupure. D’après la norme SHACL, une shape s’applique aussi à toutes les sous-classes, mais seulement si l’arbre des classes est dans les données que vous validez.

::: tip À vous de jouer
Ajoutez ` cgmes:schema:EQ` à la liste des graphes. La règle connaît maintenant l’arbre, et elle trouve le disjoncteur.
:::

Tous les outils ne font pas cela de la même façon. Les shapes qu’ENTSO-E publie pour CGMES 3.0 évitent la question et nomment chaque classe : `sh:targetClass cim:Breaker, cim:Disconnector, …`. La liste est plus longue, et elle fonctionne partout. Mais il faut que quelqu’un la garde complète.

## Qui vous dit quels graphes il faut ? {#who-tells-you-which-graphs}

Trois fois déjà, un contrôle a eu besoin de plus de données que vous ne le pensiez d’abord : la position des disjoncteurs, la frontière et l’arbre des classes. Chaque fois, il fallait que quelqu’un le sache. Un programme ne peut pas le deviner, et un graphe manquant ne donne souvent aucune erreur. Le profil lui-même a donc besoin d’une étiquette qui dit : « pour me comprendre, il vous faut aussi ceux-ci ».

Il existe un vocabulaire pour de telles étiquettes. Le W3C l’a publié en 2019, et son nom court est DX-PROF. ENTSO-E fournit déjà un petit fichier de cette forme pour chaque profil de CGMES 3.0. C’est du RDF, vous pouvez donc l’interroger :

<cim-example src="profile-needs.rq"></cim-example>

SSH s’appuie sur EQ. Les résultats du calcul de répartition s’appuient sur trois profils. L’équipement se suffit à lui-même.

Le même fichier énumère aussi ce qui fait partie d’un profil, et donne un rôle à chaque élément. `vocabulary` est le dictionnaire, avec l’arbre des classes qui vient de nous manquer. `constraints` et `validation` sont des fichiers avec des règles SHACL.

<cim-example src="profile-files.rq"></cim-example>

Avec cela, un programme peut faire le travail tout seul. Vous demandez de contrôler ce SSH. Il trouve les règles, voit qu’il lui faut aussi EQ, et charge les deux dictionnaires.

::: warning Tout n’est pas encore là
- **La frontière manque.** La description d’EQ ne nomme aucun autre profil. Personne ne vous avertit donc du nœud perdu de l’étape 2.
- **Les profils des codes de réseau ont aussi des descriptions**, par exemple pour les aléas et les actions correctives. Mais en décembre 2026, aucune d’elles ne dit de quels autres profils elle a besoin. Un aléa sans son réseau n’est que la moitié de l’histoire.
- **Une étiquette parle de profils, et non de fichiers.** Elle dit « EQ ». Elle ne dit pas l’EQ de qui, ni pour quelle heure. Pour cela, il vous faut toujours [l’en-tête du modèle](./model-header).
:::

C’est la direction que prend l’avenir. La spécification d’ENTSO-E pour les métadonnées prévoit que l’en-tête d’un jeu de données nomme la description de son profil. Le destinataire connaît alors toutes les règles applicables, sans liste envoyée par e-mail. Tant que toutes les descriptions ne sont pas complètes, considérez-les comme un bon début, et continuez à demander : toutes les données sont-elles là ?

## Ce qu’aucune règle ne peut trouver {#what-no-rule-can-find}

Si l’état dit qu’un disjoncteur est fermé, et que le disjoncteur sur le terrain est ouvert, le modèle est valide sur les huit niveaux. Il est simplement faux. « Valide » signifie « respecte ces règles ». Cela ne signifie jamais « vrai ».

Et quand un contrôle ne signale aucun problème, posez encore une question : a-t-il contrôlé quelque chose ?

*Sources : ENTSO-E Quality of CGMES Datasets and Calculations, version 4.1.4, pour les niveaux ; ENTSO-E Application Profiles, version 3.0.2, pour les contraintes et les descriptions des profils ; ENTSO-E Network Code Application Profile Library ; ENTSO-E Metadata for Dataset and Distribution Specification, version 2.4.0 ; W3C, [The Profiles Vocabulary](https://www.w3.org/TR/dx-prof/), une Working Group Note de 2019.*

Suite : [Le livre de recettes SPARQL](./cookbook)
