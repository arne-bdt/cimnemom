---
original: "53850902bcb4"
---

# Abréviations

Les sigles de ce livre et des documents d’ENTSO-E, avec la page qui les explique.

## Profils {#profiles}

| Sigle | Nom complet | Page |
|---|---|---|
| DL | Diagram Layout (disposition de diagramme) | [Un schéma et une carte](./exchange#a-drawing-and-a-map) |
| DY | Dynamics (dynamique) | [Pas dans ce livre](./not-covered) |
| EQ | Core Equipment (équipement) | [D’un seul réseau au modèle commun](./exchange) |
| EQBD | Equipment Boundary (frontière, équipement) | [Frontières](./boundaries#how-do-you-recognise-a-boundary) |
| GL | Geographical Location (positionnement géographique) | [Un schéma et une carte](./exchange#a-drawing-and-a-map) |
| OP | Operation (exploitation) | [Pas dans ce livre](./not-covered) |
| SC | Short Circuit (court-circuit) | [Pas dans ce livre](./not-covered) |
| SSH | Steady State Hypothesis (hypothèse en régime établi) | [D’un seul réseau au modèle commun](./exchange) |
| SV | State Variables (variables d’état) | [Résultats du calcul de répartition](./power-flow) |
| TP | Topology (topologie) | [Topologie](./topology) |
| TPBD | Topology Boundary (frontière, topologie), seulement avant CGMES 3.0 | [Frontières](./boundaries#how-do-you-recognise-a-boundary) |

## Réseaux électriques {#power-systems}

| Sigle | Nom complet | Signification |
|---|---|---|
| CGM | Common grid model, modèle de réseau commun (MRC) | Les réseaux de nombreux gestionnaires [réunis](./exchange#from-individual-to-common) |
| DSO | Distribution system operator, gestionnaire de réseau de distribution (GRD) | Il exploite un réseau régional ou local. |
| HVDC | High-voltage direct current, courant continu à haute tension | Une liaison à courant continu, avec un convertisseur à chaque extrémité |
| IGM | Individual grid model, modèle de réseau individuel (MRI) | Le modèle d’[un seul gestionnaire](./exchange#from-individual-to-common) |
| MAS | Modelling authority set, ensemble d’autorités de modèle | La part d’un modèle dont [un même acteur](./model-header) est responsable |
| N-1 | Tous les éléments sauf un | [Et si une ligne déclenche ?](./power-flow#what-if-a-line-fails) |
| PATL | Permanent admissible transmission loading, intensité maximale admissible en permanence | La [limite](./numbers#is-the-line-overloaded) valable en permanence |
| RCC | Regional coordination centre, centre de coordination régional | Il assemble les modèles de sa région. |
| TATL | Temporarily admissible transmission loading, transit maximal admissible temporaire | Une [limite](./numbers#is-the-line-overloaded) pour quelques minutes |
| TSO | Transmission system operator, gestionnaire de réseau de transport (GRT) | Il exploite le réseau à haute tension d’un pays ou d’une partie d’un pays. |

## Normes et données {#standards-and-data}

| Sigle | Nom complet | Signification |
|---|---|---|
| CGMES | Common Grid Model Exchange Standard | [Les règles de l’échange](./why-cim#what-cgmes-is) |
| CIM | Common Information Model, modèle d’information commun | [Les mots pour un système électrique](./why-cim#what-cim-is) |
| CIMXML | CIM en XML | [Le format de fichier](./identity#the-mrid) |
| ENTSO-E | European Network of Transmission System Operators for Electricity, le réseau européen des gestionnaires de réseau de transport d’électricité | Il publie les profils et les données de test de ce livre. |
| IEC | International Electrotechnical Commission, Commission électrotechnique internationale (CEI) | Elle tient CIM à jour. |
| IRI | Internationalized Resource Identifier | [L’adresse d’une chose](./what-is-rdf#things-and-values) en RDF |
| mRID | Master resource identifier | [L’identifiant d’un objet](./identity#the-mrid) |
| NC | Network code, code de réseau | Un règlement européen. Les profils des codes de réseau ne sont [pas dans ce livre](./not-covered). |
| RDF | Resource Description Framework | [Des faits sous forme de triplets](./what-is-rdf) |
| RDFS | RDF Schema | Le langage des [dictionnaires](./dictionary) |
| DX-PROF | Profiles Vocabulary du W3C, de son groupe pour l’échange de jeux de données (DX) | [Que veut dire « valide » ?](./validity#who-tells-you-which-graphs) |
| SHACL | Shapes Constraint Language | [Des règles pour les données](./validate-the-breakers) |
| SPARQL | SPARQL Protocol and RDF Query Language | [Des questions posées aux données](./find-the-breakers). Et oui, le premier S veut bien dire SPARQL. |
| UUID | Universally unique identifier | Le long nombre aléatoire dans un mRID |

Vous ne trouvez pas un mot ? C’est peut-être le nom d’une classe ou d’une propriété. Dans ce cas, interrogez le [dictionnaire](./dictionary).

*Sources : les vocabulaires CGMES 3.0 pour les profils et les limites ; les pages citées dans les tableaux pour tous les autres mots.*
