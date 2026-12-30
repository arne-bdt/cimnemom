---
original: "309647c3c5f0"
---

# Contrôler les disjoncteurs

Jusqu’ici, vous avez cherché les problèmes vous-même. Vous lisiez un tableau et vous remarquiez que quelque chose était bizarre. Une machine ne sait pas s’étonner. Il lui faut une règle.

SHACL est un langage pour de telles règles. Une règle s’appelle une shape (une « forme »). Cette shape dit : chaque disjoncteur a exactement une valeur pour `cim:Switch.open`, et cette valeur est vraie ou fausse.

<cim-example src="breaker-shape.ttl"></cim-example>

Aucun résultat. Les 439 disjoncteurs de Svedala respectent la règle.

## Lire la shape {#read-the-shape}

- `sh:targetClass cim:Breaker` : contrôler chaque disjoncteur.
- `sh:path cim:Switch.open` : regarder cette propriété.
- `sh:minCount 1` et `sh:maxCount 1` : il doit y avoir exactement une valeur.
- `sh:datatype xsd:boolean` : elle doit être vraie ou fausse.
- `sh:message` : afficher ceci quand la règle n’est pas respectée.

Sous la shape se trouve une liste de graphes. La règle ne peut voir que les données de ces graphes, et elle les voit comme un seul. Il nous en faut deux : EQ et SSH. Ici, nous le savions. [Plus tard](./validity#who-tells-you-which-graphs), vous verrez comment un programme peut le découvrir.

## Cassez-la {#break-it}

Un contrôle qui ne trouve rien est ennuyeux, et suspect. Fonctionne-t-il seulement ? Modifiez quelque chose pour le savoir.

- Remplacez `cim:Switch.open` par `cim:Switch.opne`. Maintenant, tous les disjoncteurs enfreignent la règle. La shape ne peut pas savoir que vous avez fait une faute de frappe. Elle voit seulement que personne n’a de valeur pour cette propriété. Le tableau montre l’objet qui enfreint la règle (le nœud ciblé, « focus node »), la sorte de règle et la propriété.
- Réinitialisez. Remplacez `cim:Breaker` par `cim:Braker`. Aucun résultat. C’est la version dangereuse de la même faute de frappe : une shape qui ne contrôle rien réussit toujours.
- Réinitialisez. Retirez `cgmes:model:SSH` de la liste des graphes. De nouveau, tous les disjoncteurs enfreignent la règle. Les données sont bonnes, mais la règle ne les voit pas.

Le deuxième cas justifie une bonne habitude : testez chaque nouvelle règle avec des données qui doivent échouer.

Suite : [Que veut dire « valide » ?](./validity)
