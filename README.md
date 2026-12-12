# Celeste SMP

Un seul plugin Paper 1.21.11 (Java 21) pour un serveur **survie vanilla** : le gameplay ne change pas, on ajoute des outils.

- **Menus en coffre** : `/team` (team) et `/staff` (moderation + administration). Tout se fait en cliquant.
- **Grades** brillants (Owner, Admin, Moderateur, Helper, VIP+, VIP, Joueur), pseudo toujours blanc.
- **Chat** `TAG GRADE | Pseudo » message`, tab et scoreboard avec lueur blanche qui defile sur "CELESTE SMP".
- **Mort** : son de Wither pour tout le monde + ban de 3 jours. `/unbandeath <joueur>` pour lever.
- **Revive Totem** : craft `NDN / DTD / NDN` (N = lingot de netherite, D = bloc de diamant, T = trident). Clic droit = liste des morts, clic sur un joueur = revive.
- **Moderation** (via `/staff`) : warn, kick, mute, ban, gel, historique, invsee, enderchest, vanish.
- **Anti-cheat** + blocage des mods de carte (JourneyMap, VoxelMap, Xaero).
- Webhooks Discord : `plugins/CelesteScoreboard/alerts.yml`.

Config : `config.yml` (`death-ban-hours`, `death-ban-exempt-admins`, `team-max-members`).
