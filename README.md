# Celeste SMP

Un seul plugin Paper 1.21 (Java 21) qui regroupe plus de 50 fonctionnalités pour Celeste SMP.

| Domaine | Contenu |
|---|---|
| Affichage | scoreboard animé, tab trié par grade (en-tête, pied de page, ping, TPS), tag de grade et de team au-dessus des têtes |
| Grades | roles.yml, `/mettre`, `/role`, `/rolesreload`, permissions automatiques, chat formaté |
| Teams | `/team` (create, invite, accept, leave, kick, promote, demote, owner, disband, info, list, ffire, sethome, home, color), `/tc` chat de team, tirs amis désactivés par défaut |
| Twist PvP | étoiles ✦, kills, morts, séries, primes (`/bounty`), `/pay`, `/top`, combat tag, déco en combat = mort, protection de respawn |
| Twist événement | étoile filante toutes les 30 min (`/meteor`) : le premier qui clique dessus gagne des étoiles et des diamants |
| Modération | ban, tempban, ipban, mute, tempmute, warn, kick, freeze, history, check, banlist, mutelist, alts, clearchat, invsee, endersee, webhooks Discord |
| Anti-cheat | fly, speed, step, no-fall, jesus, phase, reach, killaura, autoclick, fastplace, nuker, scaffold, blockreach (alerte seulement par défaut) |
| Mods interdits | JourneyMap, VoxelMap, Xaero's Minimap (kick + alerte Discord) |
| Utilitaires | spawn, homes, back, tpa, warps, rtp, msg/r, heal, feed, gm, speed, vanish, broadcast, ping, playtime, rules, discord, workbench, enderchest, hat |

## Compilation
GitHub Actions compile à chaque commit (onglet Actions) et publie le jar dans Releases.
Localement : `mvn package` (le jar est dans `target/`).

## Installation
1. Mets le jar dans `plugins/` (un seul exemplaire), supprime l'ancien `roles.yml` s'il existe, relance le serveur.
2. Colle tes URLs de webhook Discord dans `plugins/CelesteScoreboard/alerts.yml`.
3. Donne-toi le grade : `/mettre TonPseudo owner` depuis la console.
