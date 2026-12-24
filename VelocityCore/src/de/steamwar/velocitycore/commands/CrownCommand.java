/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
 *
 *   This program is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU Affero General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   This program is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *   GNU Affero General Public License for more details.
 *
 *   You should have received a copy of the GNU Affero General Public License
 *   along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.steamwar.velocitycore.commands;

import com.velocitypowered.api.proxy.Player;
import de.steamwar.command.PreviousArguments;
import de.steamwar.command.SWCommand;
import de.steamwar.command.TypeMapper;
import de.steamwar.linkage.EventMode;
import de.steamwar.linkage.Linked;
import de.steamwar.messages.Chatter;
import de.steamwar.messages.Message;
import de.steamwar.sql.GameModeConfig;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.velocitycore.ArenaMode;
import de.steamwar.velocitycore.VelocityCore;
import de.steamwar.velocitycore.crown.CrownLine;
import de.steamwar.velocitycore.crown.CrownManager;
import de.steamwar.velocitycore.crown.Reign;
import net.kyori.adventure.text.event.ClickEvent;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Linked
@EventMode(false)
public class CrownCommand extends SWCommand {

    private static final int HISTORY_SIZE = 5;

    public CrownCommand() {
        super("crown", "crowns", "krone");
    }

    @Register(description = "CROWN_HELP")
    public void overview(Chatter sender) {
        List<GameModeConfig<String, String>> modes = CrownManager.getModes();
        if (modes.isEmpty()) {
            sender.system("CROWN_NONE");
            return;
        }

        Instant now = Instant.now();
        sender.system("CROWN_OVERVIEW");
        for (GameModeConfig<String, String> mode : modes) {
            Message hover = new Message("CROWN_HOVER_INFO");
            ClickEvent click = ClickEvent.runCommand("/crown " + mode.getChatName());

            Reign reign = CrownManager.getLine(mode).current();
            if (reign == null) {
                sender.prefixless("CROWN_OVERVIEW_VACANT", hover, click, mode.GameName);
            } else {
                sender.prefixless("CROWN_OVERVIEW_HELD", hover, click, mode.GameName, SteamwarUser.byId(reign.holder()), CrownManager.duration(reign.duration(now)), new Message("CROWN_DEFENCES", reign.defences()));
            }
        }
    }

    @Register(description = "CROWN_HELP_MODE")
    public void mode(Chatter sender, @Mapper("crownMode") GameModeConfig<String, String> mode) {
        CrownLine line = CrownManager.getLine(mode);
        List<Reign> reigns = line.reigns();
        Reign current = line.current();
        Instant now = Instant.now();

        sender.system("CROWN_MODE", mode.GameName);
        if (current == null) {
            sender.prefixless("CROWN_MODE_VACANT", new Message("CROWN_HOVER_FIGHT"), ClickEvent.suggestCommand("/fight " + mode.getChatName()));
        } else {
            printHolder(sender, mode, current, now);
        }
        if (reigns.isEmpty()) return;

        List<Reign> history = new ArrayList<>(reigns);
        history.remove(current);
        Collections.reverse(history);
        history = history.subList(0, Math.min(HISTORY_SIZE, history.size()));

        Reign longest = Collections.max(reigns, Comparator.comparing(reign -> reign.duration(now)));
        Reign strongest = Collections.max(reigns, Comparator.comparingInt(Reign::defences));
        Reign first = reigns.get(0);

        Set<Integer> shown = history.stream().map(Reign::holder).collect(Collectors.toCollection(HashSet::new));
        Collections.addAll(shown, longest.holder(), strongest.holder(), first.holder());
        SteamwarUser.batchCache(shown);

        sender.prefixless("CROWN_RECORD_LONGEST", SteamwarUser.byId(longest.holder()), CrownManager.duration(longest.duration(now)));
        if (strongest.defences() > 0) {
            sender.prefixless("CROWN_RECORD_DEFENCES", SteamwarUser.byId(strongest.holder()), new Message("CROWN_DEFENCES", strongest.defences()));
        }
        sender.prefixless("CROWN_FIRST", new Message("CROWN_HOVER_REPLAY"), replay(first), SteamwarUser.byId(first.holder()), Date.from(first.start()), reigns.stream().map(Reign::holder).distinct().count());

        if (history.isEmpty()) return;
        sender.prefixless("CROWN_HISTORY");
        for (Reign reign : history) {
            sender.prefixless("CROWN_HISTORY_ENTRY", new Message("CROWN_HOVER_REPLAY"), replay(reign), SteamwarUser.byId(reign.holder()), Date.from(reign.start()), CrownManager.duration(reign.duration(now)), new Message("CROWN_DEFENCES", reign.defences()));
        }
    }

    private void printHolder(Chatter sender, GameModeConfig<String, String> mode, Reign reign, Instant now) {
        SteamwarUser holder = SteamwarUser.byId(reign.holder());
        sender.prefixless("CROWN_MODE_HELD", new Message("CROWN_HOVER_REPLAY"), replay(reign), holder, CrownManager.duration(reign.duration(now)), new Message("CROWN_DEFENCES", reign.defences()));
        if (reign.predecessor() != 0) {
            sender.prefixless("CROWN_MODE_PREDECESSOR", SteamwarUser.byId(reign.predecessor()));
        }
        sender.prefixless("CROWN_MODE_DEADLINE", Date.from(reign.deadline()));

        Player player = VelocityCore.getProxy().getPlayer(holder.getUUID()).orElse(null);
        if (player != null && !player.equals(sender.getPlayer())) {
            sender.prefixless("CROWN_CHALLENGE", new Message("CROWN_CHALLENGE_HOVER", holder.getUserName()), ClickEvent.suggestCommand("/challenge " + holder.getUserName() + " " + mode.getChatName()));
        }
    }

    private static ClickEvent replay(Reign reign) {
        return ClickEvent.runCommand("/replay " + reign.fight());
    }

    @Register(value = "player", description = "CROWN_HELP_PLAYER")
    public void player(Chatter sender, SteamwarUser user) {
        Instant now = Instant.now();
        boolean crowned = false;
        for (GameModeConfig<String, String> mode : CrownManager.getModes()) {
            List<Reign> reigns = CrownManager.getLine(mode).reigns().stream().filter(reign -> reign.holder() == user.getId()).toList();
            if (reigns.isEmpty()) continue;

            if (!crowned) {
                sender.system("CROWN_PLAYER", user);
                crowned = true;
            }

            boolean holds = reigns.get(reigns.size() - 1).end() == null;
            Duration total = reigns.stream().map(reign -> reign.duration(now)).reduce(Duration.ZERO, Duration::plus);
            int defences = reigns.stream().mapToInt(Reign::defences).sum();
            sender.prefixless(holds ? "CROWN_PLAYER_HOLDS" : "CROWN_PLAYER_HELD", new Message("CROWN_HOVER_INFO"), ClickEvent.runCommand("/crown " + mode.getChatName()),
                    mode.GameName, reigns.size(), CrownManager.duration(total), new Message("CROWN_DEFENCES", defences));
        }

        if (!crowned) {
            sender.system("CROWN_PLAYER_NONE", user);
        }
    }

    @Mapper(value = "crownMode", local = true)
    public TypeMapper<GameModeConfig<String, String>> crownModeMapper() {
        return new TypeMapper<>() {
            @Override
            public GameModeConfig<String, String> map(Chatter sender, PreviousArguments previousArguments, String s) {
                GameModeConfig<String, String> named = ArenaMode.getByChat(s);
                if (named == null) return null;

                return CrownManager.getModes().stream().filter(mode -> mode.Schematic.Type.equals(named.Schematic.Type)).findFirst().orElse(null);
            }

            @Override
            public Collection<String> tabCompletes(Chatter sender, PreviousArguments previousArguments, String s) {
                return CrownManager.getModes().stream().map(GameModeConfig::getChatName).toList();
            }
        };
    }
}
