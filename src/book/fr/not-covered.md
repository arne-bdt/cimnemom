---
original: "2fa01e6143da"
---

# Ce que ce livre ne traite pas

Ce livre explique comment lire, interroger et contrôler un modèle de réseau pour un calcul de répartition. CIM et CGMES peuvent faire davantage. Voici ce que nous avons laissé de côté, et où vous le trouverez.

## Dans CGMES {#parts-of-cgmes}

| Sujet | De quoi il s’agit | Où chercher |
|---|---|---|
| Court-circuit (SC) | D’autres valeurs pour les mêmes équipements, par exemple la résistance homopolaire d’une ligne | Ce livre contient le dictionnaire `cgmes:schema:SC`, et vous pouvez [l’interroger](./dictionary). Les données de Svedala, elles, ne contiennent pas ces valeurs. |
| Dynamique (DY) | Le comportement des machines et des régulateurs dans les secondes qui suivent un défaut | [Profils d’application pour CGMES 3.0](https://github.com/entsoe/CGMES-AP) |
| Exploitation (OP) | Les mesures, et leur lien avec les équipements | Ce livre contient le dictionnaire `cgmes:schema:OP`, mais pas de données |
| Courant continu | Les convertisseurs et les lignes à courant continu. Leurs classes sont dans EQ, et leurs valeurs de consigne dans SSH. | Les dictionnaires. Svedala n’a que du courant alternatif. |
| Schémas et cartes (DL, GL) | Nous [disons seulement ce que c’est](./exchange#a-drawing-and-a-map). | Les mêmes profils d’application |
| Échanges d’une zone avec ses voisines | `cim:ControlArea` et `cim:TieFlow` disent quelle puissance une zone doit importer ou exporter. | Le dictionnaire, mais lisez l’avertissement ci-dessous. |

::: warning Le signe de l’échange net
Le vocabulaire dit qu’une valeur positive de `cim:ControlArea.netInterchange` est une importation. Le guide d’ENTSO-E pour le modèle de réseau commun dit qu’une position nette positive est une exportation. Svedala suit le vocabulaire : ce réseau exporte 623 MW, et sa valeur est de −622,5. Mettez-vous d’accord avec votre partenaire avant d’utiliser cette valeur.
:::

## Autour de CGMES {#around-cgmes}

- **Les processus des codes de réseau.** Les aléas, les actions correctives, les programmes et la disponibilité des équipements ont leurs propres profils, les [profils des codes de réseau](https://github.com/entsoe/NC-AP). Ils font référence aux objets d’EQ par leurs [identifiants](./identity). Nous n’utilisons que les classes pour les [points frontières](./boundaries).
- **La basse tension et les phases prises séparément.** CGMES décrit des réseaux dont les trois phases sont équilibrées. CIM a d’autres classes pour les réseaux de distribution, dans la série IEC 61968.
- **Les marchés.** Ils ont leur propre série de normes, IEC 62325.
- **Les modèles plus anciens.** La page sur votre propre réseau présente les [différences de CGMES 2.4.15](./own-data#older-models).

## Ce qui n’est pas du tout le sujet de ce livre {#not-a-subject-of-this-book-at-all}

- **Les mathématiques du calcul de répartition.** Nous ne faisons que [lire son résultat](./power-flow).
- **Un test de votre logiciel.** ENTSO-E a un dispositif pour cela, l’[évaluation de la conformité](https://www.entsoe.eu/data/cim/cim-conformity-and-interoperability/).
- **Les règles que vous devez respecter.** Nous citons quelques documents, mais seule compte la version en vigueur de chacun. La plupart se trouvent dans la [bibliothèque CGMES](https://www.entsoe.eu/data/cim/cim-for-grid-models-exchange/) d’ENTSO-E.

*Sources : les vocabulaires CGMES 3.0 ; ENTSO-E CGM Building Process Implementation Guide, version 2.0, sur la position nette ; les pages d’ENTSO-E citées en lien.*
