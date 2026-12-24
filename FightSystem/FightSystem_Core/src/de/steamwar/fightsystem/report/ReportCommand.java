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

package de.steamwar.fightsystem.report;

import de.steamwar.command.PreviousArguments;
import de.steamwar.command.TypeMapper;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.commands.FightSWCommand;
import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.inventory.SWAnvilInv;
import de.steamwar.inventory.SWInventory;
import de.steamwar.inventory.SWItem;
import de.steamwar.inventory.SWListInv;
import de.steamwar.linkage.Linked;
import de.steamwar.message.Message;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.List;

@Linked
public class ReportCommand extends FightSWCommand {

    private static final Message msg = FightSystem.getMessage();

    public ReportCommand() {
        super(SchematicReports.ENABLED, SchematicReports.STATES, "report");
        // The linker of the FightSystem does not set it, without it help and invalid teams would show nothing
        setMessage(msg);
    }

    @Register(description = "REPORT_HELP")
    public void report(@Validator Player player) {
        SWInventory inv = new SWInventory(player, 9, msg.parse("REPORT_TEAM_TITLE", player));
        addTeam(player, inv, 2, Fight.getBlueTeam());
        addTeam(player, inv, 6, Fight.getRedTeam());
        inv.open();
    }

    @Register(description = "REPORT_TEAM_HELP")
    public void report(@Validator Player player, @ErrorMessage("UNKNOWN_TEAM") FightTeam team, String... text) {
        selectRule(player, team, String.join(" ", text));
    }

    private void addTeam(Player player, SWInventory inv, int slot, FightTeam team) {
        inv.setItem(slot, Material.CAULDRON, msg.parse("REPORT_TEAM", player, team.getColoredName()), click -> {
            player.closeInventory();
            selectRule(player, team, "");
        });
    }

    private void selectRule(Player player, FightTeam team, String text) {
        SchematicReports.Attempt attempt = new SchematicReports.Attempt(player, team);
        SchematicReports.check(attempt, rejection -> {
            if (rejection != null) {
                sendRejection(player, rejection);
                return;
            }

            List<SWListInv.SWListEntry<ReportRule>> rules = ReportRule.all().stream()
                    .map(rule -> new SWListInv.SWListEntry<>(new SWItem(Material.PAPER, rule.displayName(player)), rule))
                    .toList();
            new SWListInv<>(player, msg.parse("REPORT_RULE_TITLE", player), rules, (click, rule) -> confirm(player, attempt, rule, text)).open();
        });
    }

    private void confirm(Player player, SchematicReports.Attempt attempt, ReportRule rule, String text) {
        SWInventory inv = new SWInventory(player, 9, msg.parse("REPORT_CONFIRM_TITLE", player));
        inv.setItem(0, Material.PAPER, rule.displayName(player), click -> {
        });
        inv.setItem(4, Material.NAME_TAG, msg.parse(text.isBlank() ? "REPORT_TEXT_ADD" : "REPORT_TEXT", player, text), click -> {
            SWAnvilInv anvilInv = new SWAnvilInv(player, msg.parse("REPORT_TEXT_TITLE", player), text);
            anvilInv.setItem(Material.NAME_TAG);
            // The anvil closes the open inventory after the callback
            anvilInv.setCallback(input -> Bukkit.getScheduler().runTask(FightSystem.getPlugin(), () -> confirm(player, attempt, rule, input)));
            anvilInv.open();
        });
        inv.setItem(8, Material.LIME_DYE, msg.parse("REPORT_SEND", player), click -> {
            player.closeInventory();
            SchematicReports.report(attempt, rule, text.isBlank() ? null : text.trim(), rejection -> {
                if (rejection == null) {
                    msg.send("REPORT_SENT", player);
                } else {
                    sendRejection(player, rejection);
                }
            });
        });
        inv.open();
    }

    private void sendRejection(Player player, SchematicReports.Rejection rejection) {
        msg.send("REPORT_REJECTED_" + rejection.name(), player);
    }

    @ClassMapper(value = FightTeam.class, local = true)
    public TypeMapper<FightTeam> teamMapper() {
        return new TypeMapper<>() {
            @Override
            public FightTeam map(CommandSender sender, PreviousArguments previousArguments, String input) {
                return Fight.getTeamByName(input);
            }

            @Override
            public Collection<String> tabCompletes(CommandSender sender, PreviousArguments previousArguments, String input) {
                return Fight.teams().stream().map(FightTeam::getName).toList();
            }
        };
    }
}
