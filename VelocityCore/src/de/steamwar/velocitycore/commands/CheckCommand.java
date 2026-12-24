/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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

import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import de.steamwar.command.SWCommand;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.LinkedTimer;
import de.steamwar.messages.Chatter;
import de.steamwar.messages.Message;
import de.steamwar.messages.PlayerChatter;
import de.steamwar.persistent.Bauserver;
import de.steamwar.sql.*;
import de.steamwar.velocitycore.ArenaMode;
import de.steamwar.velocitycore.SchematicEvidence;
import de.steamwar.velocitycore.ServerStarter;
import de.steamwar.velocitycore.VelocityCore;
import de.steamwar.velocitycore.discord.DiscordBot;
import de.steamwar.velocitycore.discord.util.DiscordAlert;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;

import java.awt.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.List;
import java.util.function.BooleanSupplier;

@Linked
public class CheckCommand extends SWCommand {
    private static final Map<UUID, CheckSession> currentCheckers = new HashMap<>();
    private static final Map<Integer, CheckSession> currentSchems = new HashMap<>();

    public static boolean isChecking(Player player) {
        return currentCheckers.containsKey(player.getUniqueId());
    }

    public static SchematicNode getCheckingSchem(Player player) {
        return currentCheckers.get(player.getUniqueId()).schematic;
    }

    private static Message getWaitTime(Timestamp waitingSince) {
        long waitedMillis = Timestamp.from(Instant.now()).getTime() - waitingSince.getTime();
        String color;
        if (waitedMillis > 48L * 60 * 60 * 1000) color = "4";
        else if (waitedMillis > 24L * 60 * 60 * 1000) color = "c";
        else if (waitedMillis > 12L * 60 * 60 * 1000) color = "6";
        else if (waitedMillis > 4L * 60 * 60 * 1000) color = "e";
        else color = "a";
        long hours = waitedMillis / 3600000;
        long minutes = (waitedMillis - hours * 3600000) / 60000;
        return new Message("CHECK_LIST_WAIT", color, hours, (minutes < 10) ? "0" + minutes : minutes);
    }

    public CheckCommand() {
        super("check");
    }

    @LinkedTimer(delay = 10, period = 10, unit = LinkedTimer.Unit.MINUTES)
    private static void sendReminders() {
        Chatter.allStream().forEach(CheckCommand::sendReminder);
    }

    @Override
    protected boolean hasPermission(SimpleCommand.Invocation invocation) {
        SteamwarUser user = Chatter.of(invocation.source()).user();
        if (user.perms().contains(UserPerm.CHECK)) return true;
        return GameModeConfig.getAll()
                .stream()
                .anyMatch(gameMode -> gameMode.Checkers.contains(user.getId()));
    }

    private static Map<SchematicNode, SteamwarUser> getSchematics(SteamwarUser user) {
        Map<SchematicNode, SteamwarUser> map = new HashMap<>();
        for (SchematicNode schematicNode : getSchemsToCheck()) {
            if (!mayCheck(user, schematicNode)) continue;
            CheckSession checkSession = currentSchems.get(schematicNode.getId());
            map.put(schematicNode, checkSession == null ? null : checkSession.checker.user());
        }
        return map;
    }

    private static boolean mayCheck(SteamwarUser user, SchematicNode schematic) {
        GameModeConfig<String, String> gameModeConfig = ArenaMode.getBySchemType(schematic.getSchemtype());
        if (gameModeConfig == null) gameModeConfig = GameModeConfig.getDefaults();
        if (user.hasPerm(UserPerm.ADMINISTRATION)) return true;
        if (gameModeConfig.Checkers.isEmpty() && user.hasPerm(UserPerm.CHECK)) return true;
        return gameModeConfig.Checkers.contains(user.getId());
    }

    public static void sendReminder(Chatter chatter) {
        Map<SchematicNode, SteamwarUser> schematics = getSchematics(chatter.user());
        if (schematics.isEmpty()) return;
        long needsChecking = schematics.entrySet().stream().filter(entry -> entry.getValue() == null).count();
        if (needsChecking == 0) return;
        chatter.system("CHECK_REMINDER", new Message("CHECK_REMINDER_HOVER"), ClickEvent.runCommand("/check list"), needsChecking);
    }

    @Register(value = "list", description = "CHECK_HELP_LIST")
    public void list(Chatter sender) {
        List<QueuedSchematic> queue = getSchematics(sender.user()).entrySet().stream()
                .map(entry -> QueuedSchematic.of(entry.getKey(), entry.getValue()))
                .sorted(QueuedSchematic.ORDER)
                .toList();

        sender.system("CHECK_LIST_HEADER", queue.size());

        for (QueuedSchematic queued : queue) {
            SchematicNode schematic = queued.schematic();
            Message lock = queued.priority().description();
            if (queued.checker() == null) {
                sender.prefixless("CHECK_LIST_TO_CHECK",
                        new Message("CHECK_LIST_TO_CHECK_HOVER"),
                        ClickEvent.runCommand("/check schematic " + schematic.getId()),
                        getWaitTime(queued.waitingSince()),
                        schematic.getSchemtype().getKuerzel(),
                        SteamwarUser.byId(schematic.getOwner()).getUserName(),
                        schematic.getName(),
                        lock);
            } else {
                sender.prefixless("CHECK_LIST_CHECKING",
                        new Message("CHECK_LIST_CHECKING_HOVER"),
                        ClickEvent.runCommand("/join " + queued.checker().getUserName()),
                        getWaitTime(queued.waitingSince()),
                        schematic.getSchemtype().getKuerzel(),
                        SteamwarUser.byId(schematic.getOwner()).getUserName(),
                        schematic.getName(),
                        queued.checker().getUserName(),
                        lock);
            }
        }
    }

    private enum Priority {
        LOCKED_HARD("CHECK_LIST_LOCKED_HARD"),
        LOCKED_SOFT("CHECK_LIST_LOCKED_SOFT"),
        SUBMITTED("CHECK_LIST_SUBMITTED");

        private final String message;

        Priority(String message) {
            this.message = message;
        }

        private Message description() {
            return new Message(message);
        }

        private static Priority of(SchematicNode schematic) {
            return switch (schematic.getApprovalState()) {
                case QUEUED_HARD -> LOCKED_HARD;
                case QUEUED_SOFT -> LOCKED_SOFT;
                default -> SUBMITTED;
            };
        }
    }

    /**
     * @param checker null if nobody checks it right now
     * @param points  of the open reports, only decides between soft locked schematics
     * @param signals number of different limits exceeded in fights, only decides between soft locked schematics
     */
    private record QueuedSchematic(SchematicNode schematic, SteamwarUser checker, Priority priority, int points, int signals, Timestamp waitingSince) {

        private static final Comparator<QueuedSchematic> ORDER = Comparator.comparing(QueuedSchematic::priority)
                .thenComparing(QueuedSchematic::points, Comparator.reverseOrder())
                .thenComparing(QueuedSchematic::signals, Comparator.reverseOrder())
                .thenComparing(QueuedSchematic::waitingSince);

        private static QueuedSchematic of(SchematicNode schematic, SteamwarUser checker) {
            Priority priority = Priority.of(schematic);
            // Renaming or moving a schematic changes its last update, so the owner could move a locked one back
            SchematicLock lock = priority == Priority.SUBMITTED ? null : SchematicLock.getLatest(schematic);
            Timestamp waitingSince = lock == null ? schematic.getLastUpdate() : lock.getCreatedAt();
            if (priority != Priority.LOCKED_SOFT) return new QueuedSchematic(schematic, checker, priority, 0, 0, waitingSince);

            SchematicEvidence evidence = new SchematicEvidence(schematic);
            return new QueuedSchematic(schematic, checker, priority, evidence.getPoints(), evidence.getViolations().size(), waitingSince);
        }
    }

    @Register(value = "schematic", noTabComplete = true)
    public void schematic(PlayerChatter sender, String schemID) {
        if (isChecking(sender.getPlayer())) {
            sender.system("CHECK_SCHEMATIC_ALREADY_CHECKING");
            return;
        }

        SchematicNode schem = SchematicNode.getSchematicNode(Integer.parseInt(schemID));
        if (schem == null || !schem.awaitsCheck()) {
            sender.system("CHECK_SCHEMATIC_NOT_WAITING");
            return;
        }
        if (!mayCheck(sender.user(), schem)) {
            sender.system("CHECK_SCHEMATIC_EVENT");
            return;
        }
        if (schem.getOwner() == sender.user().getId() && !sender.user().hasPerm(UserPerm.ADMINISTRATION)) {
            sender.system("CHECK_SCHEMATIC_OWN");
            return;
        }

        int playerTeam = sender.user().hasPerm(UserPerm.MODERATION) ? 0 : sender.user().getTeam();
        if (playerTeam != 0 && SteamwarUser.byId(schem.getOwner()).getTeam() == playerTeam) {
            sender.system("CHECK_SCHEMATIC_OWN_TEAM");
            return;
        }

        CheckSession checkSession = currentSchems.get(schem.getId());
        if (checkSession != null) {
            Optional<ServerConnection> serverConnection = checkSession.checker.getPlayer().getCurrentServer();
            if (serverConnection.isPresent()) {
                sender.getPlayer().createConnectionRequest(serverConnection.get().getServer()).fireAndForget();
                return;
            }
        }
        new CheckSession(sender, schem);
    }

    @Register(value = "cancel", description = "CHECK_HELP_CANCEL")
    @Register("abort")
    public void abortCommand(PlayerChatter sender) {
        abort(sender.getPlayer());
    }

    public static void abort(Player player) {
        if (notChecking(player)) return;

        Chatter.of(player).system("CHECK_ABORT");
        currentCheckers.get(player.getUniqueId()).abort();
    }

    @Register(value = "next", description = "CHECK_HELP_NEXT")
    public void next(PlayerChatter sender) {
        if (notChecking(sender.getPlayer())) return;

        currentCheckers.get(sender.getPlayer().getUniqueId()).next();
    }

    @Register(value = "accept")
    public void accept(PlayerChatter sender) {
        next(sender);
    }

    @Register(value = "decline", description = "CHECK_HELP_DECLINE")
    public void decline(PlayerChatter sender) {
        if (notChecking(sender.getPlayer())) return;

        currentCheckers.get(sender.getPlayer().getUniqueId()).markDeclined();
    }

    @Register(value = "decline", description = "CHECK_HELP_DECLINE")
    public void decline(PlayerChatter sender, String... message) {
        if (notChecking(sender.getPlayer())) return;

        currentCheckers.get(sender.getPlayer().getUniqueId()).decline(String.join(" ", message));
    }

    @Register(value = "unfounded", noTabComplete = true)
    public void unfounded(PlayerChatter sender, int report) {
        if (notChecking(sender.getPlayer())) return;

        currentCheckers.get(sender.getPlayer().getUniqueId()).toggleUnfounded(report);
    }

    /**
     * Takes a submitted or locked schematic out of the queue. The proxy does this and not the game server, because it knows the
     * running checks and caches the punishments.
     *
     * @param rejectionAccepted if the owner was told that the withdrawal counts like a declined schematic
     */
    public static void withdraw(SteamwarUser owner, int schematicId, boolean rejectionAccepted) {
        Chatter chatter = Chatter.of(owner);
        SchematicNode schematic = SchematicNode.byId(schematicId);
        if (schematic == null || schematic.getOwner() != owner.getId() || !schematic.awaitsCheck()) {
            chatter.system("CHECK_WITHDRAW_NOT_WAITING");
            return;
        }
        if (currentSchems.containsKey(schematicId)) {
            chatter.system("CHECK_WITHDRAW_CHECKING");
            return;
        }

        // The lock can have changed since the owner opened the GUI
        GameModeConfig<String, String> mode = GameModeConfig.getBySchematicType(schematic.getSchemtype());
        boolean rejection = SchemCheckEscalation.isWithdrawalRejection(schematic, mode);
        if (rejection && !rejectionAccepted) {
            chatter.system("CHECK_WITHDRAW_REJECTION");
            return;
        }
        boolean selfCheck = SchemCheckEscalation.canReplaceManualCheck(schematic, mode);
        if (!schematic.withdraw()) {
            chatter.system("CHECK_WITHDRAW_NOT_WAITING");
            return;
        }

        // The reports stay open, they still count if the same version is submitted again
        schematic.setPrepared(false);
        chatter.system("CHECK_WITHDRAWN", schematic.getName());
        if (selfCheck) chatter.system("CHECK_WITHDRAWN_SELFCHECK");
        if (rejection) {
            PunishmentCommand.escalateSchemCheck(owner, chatter.parseToPlain("CHECK_WITHDRAWN_REASON", schematic.getName()));
        }
    }

    /**
     * @return all submitted and locked schematics, in no particular order
     */
    public static List<SchematicNode> getSchemsToCheck() {
        List<SchematicNode> schematicList = new ArrayList<>();

        for (SchematicType type : SchematicType.values()) {
            if (type.check()) {
                schematicList.addAll(SchematicNode.getAllSchematicsOfType(type));
            }
        }
        // Hard locked ones have the check type
        schematicList.addAll(SchematicNode.getAllSchematicsInState(SchematicNode.ApprovalState.QUEUED_SOFT));
        return schematicList;
    }

    private static boolean notChecking(Player player) {
        if (!isChecking(player)) {
            Chatter.of(player).system("CHECK_NOT_CHECKING");
            return true;
        }
        return false;
    }

    private static class CheckSession {
        private final PlayerChatter checker;
        private final SchematicNode schematic;
        private final Timestamp startTime;
        private final ListIterator<String> checkList;
        private String currentQuestion;
        private final List<String> declinedQuestions = new ArrayList<>();
        private final SchematicEvidence evidence;
        private final Set<Integer> unfoundedReports = new HashSet<>();

        private CheckSession(PlayerChatter checker, SchematicNode schematic) {
            this.checker = checker;
            this.schematic = schematic;
            this.startTime = Timestamp.from(Instant.now());
            this.evidence = new SchematicEvidence(schematic);
            this.checkList = GameModeConfig.getBySchematicType(schematic.getSchemtype()).CheckQuestions.listIterator();

            GameModeConfig<String, String> mode = GameModeConfig.getBySchematicType(schematic.getSchemtype());
            new ServerStarter().check(mode, mode.getRandomMap(), checker.getPlayer(), schematic.getId()).callback(subserver -> {
                currentCheckers.put(checker.user().getUUID(), this);
                currentSchems.put(schematic.getId(), this);

                for (CheckedSchematic previous : CheckedSchematic.previousChecks(schematic)) {
                    checker.prefixless("CHECK_SCHEMATIC_PREVIOUS", previous.getEndTime(), SteamwarUser.byId(previous.getValidator()).getUserName(), previous.getDeclineReason());
                }
                evidence.show(checker);
                next();
            }).start();
        }

        private void next() {
            if (!checkList.hasNext()) {
                if (declinedQuestions.isEmpty()) {
                    accept();
                } else {
                    checker.system("CHECK_DECLINED_QUESTIONS");
                    int i = 1;
                    for (String s : declinedQuestions) {
                        checker.prefixless("CHECK_DECLINED_QUESTION_FORMAT", i++, s);
                    }
                    declinedQuestions.clear();
                    checker.sendMessage(Component
                            .text(checker.parseToPlain("CHECK_ACCEPT"))
                            .color(NamedTextColor.GREEN)
                            .clickEvent(ClickEvent.suggestCommand("/check accept"))
                            .append(Component
                                    .text("   " + checker.parseToPlain("CHECK_DECLINE"))
                                    .color(NamedTextColor.RED)
                                    .clickEvent(ClickEvent.suggestCommand("/check decline "))));
                }
                return;
            }

            currentQuestion = checkList.next();

            checker.prefixless("PLAIN_STRING", currentQuestion);

            checker.sendMessage(Component
                    .text(checker.parseToPlain(checkList.hasNext() ? "CHECK_NEXT" : "CHECK_ACCEPT"))
                    .color(NamedTextColor.GREEN)
                    .clickEvent(ClickEvent.runCommand("/check next"))
                    .append(Component
                            .text("   " + checker.parseToPlain("CHECK_MARK_DECLINE"))
                            .color(NamedTextColor.RED)
                            .clickEvent(ClickEvent.runCommand("/check decline"))));
        }

        private void toggleUnfounded(int report) {
            if (evidence.getReports().stream().noneMatch(shown -> shown.getId().getValue() == report)) return;

            if (unfoundedReports.remove(report)) {
                checker.system("CHECK_REPORT_UNMARKED");
            } else {
                unfoundedReports.add(report);
                checker.system("CHECK_REPORT_MARKED");
            }
        }

        private void markDeclined() {
            declinedQuestions.add(currentQuestion);
            next();
        }

        private void accept() {
            SchematicNode node = getUnchangedSchematic();
            if (node == null) return;

            SchematicNode.ApprovalState state = node.getApprovalState();
            concludeCheckSession(node, "freigegeben", GameModeConfig.getBySchematicType(node.getSchemtype()).Schematic.Type, () -> {
                Chatter owner = Chatter.of(SteamwarUser.byId(schematic.getOwner()).getUUID());
                notifyTeam(new Message("CHECK_ACCEPTED_TEAM", schematic.getName(), owner.user().getUserName()));
                // The owner was not told about the soft lock
                if (state == SchematicNode.ApprovalState.QUEUED_SOFT) return true;

                boolean locked = state == SchematicNode.ApprovalState.QUEUED_HARD;
                owner.withPlayerOrOffline(
                        player -> {
                            if (locked) {
                                owner.system("CHECK_UNLOCKED", schematic.getName());
                            } else {
                                owner.system("CHECK_ACCEPTED", schematic.getSchemtype().name(), schematic.getName());
                            }
                        },
                        () -> DiscordAlert.send(owner, Color.GREEN, new Message("DC_TITLE_SCHEMINFO"), new Message(locked ? "DC_SCHEM_UNLOCKED" : "DC_SCHEM_ACCEPT", schematic.getName()), true)
                );

                return owner.getPlayer() != null;
            });
            SchematicReport.closeOpen(node, unfoundedReports, SchematicReport.Status.CLOSED);
        }

        private void decline(String reason) {
            SchematicNode node = getUnchangedSchematic();
            if (node == null) return;

            boolean selfApproved = SchemCheckEscalation.isSelfApproved(node);
            boolean locked = node.isLocked();

            concludeCheckSession(node, reason, SchematicType.Normal, () -> {
                Chatter owner = Chatter.of(SteamwarUser.byId(schematic.getOwner()).getUUID());
                owner.withPlayerOrOffline(
                        player -> {
                            if (locked) {
                                owner.system("CHECK_UNAVAILABLE", schematic.getName(), reason);
                            } else {
                                owner.system("CHECK_DECLINED", schematic.getSchemtype().name(), schematic.getName(), reason);
                            }
                        },
                        () -> DiscordAlert.send(owner, Color.RED, new Message("DC_TITLE_SCHEMINFO"), new Message(locked ? "DC_SCHEM_UNAVAILABLE" : "DC_SCHEM_DECLINE", schematic.getName(), reason), false)
                );
                notifyTeam(new Message("CHECK_DECLINED_TEAM", schematic.getName(), owner.user().getUserName(), reason));

                return owner.getPlayer() != null;
            });
            // The schematic did break the rules, so every report counts as right unless the checker marked it
            SchematicReport.closeOpen(node, unfoundedReports, SchematicReport.Status.CONFIRMED);

            if (selfApproved) {
                PunishmentCommand.escalateSchemCheck(SteamwarUser.byId(schematic.getOwner()), schematic.getName() + ": " + reason);
            }
        }

        /**
         * @return the schematic as it is stored now, null if the owner withdrew, changed or deleted it. The check is over then.
         */
        private SchematicNode getUnchangedSchematic() {
            SchematicNode node = SchematicNode.getSchematicNode(schematic.getId());
            if (node != null && node.awaitsCheck() && NodeData.getRevisions(node) == evidence.getVersion()) return node;

            checker.system("CHECK_SCHEMATIC_CHANGED");
            stop();
            return null;
        }

        private void notifyTeam(Message message) {
            Chatter.serverteam().system(message);
            DiscordBot.withBot(bot -> bot.getChecklistChannel().system(message));
        }

        private void abort() {
            SchematicNode node = SchematicNode.getSchematicNode(schematic.getId());
            if (node == null) {
                stop();
            } else {
                concludeCheckSession(node, "Prüfvorgang abgebrochen", null, () -> true);
            }
        }

        /**
         * @param node as it is stored now, it can have been locked hard since the start of the check
         * @param type null if the check was aborted
         */
        private void concludeCheckSession(SchematicNode node, String reason, SchematicType type, BooleanSupplier sendMessageIsOnline) {
            CheckedSchematic.create(node, checker.user().getId(), startTime, Timestamp.from(Instant.now()), reason, sendMessageIsOnline.getAsBoolean());
            if (type == SchematicType.Normal) {
                node.setSchemtype(type);
                node.setPrepared(false);
            } else if (type != null) {
                node.setSchemtype(type, SchematicNode.ApprovalState.MANUAL_APPROVED);
            }
            stop();
        }

        private void stop() {
            remove();
            VelocityCore.schedule(() -> {
                Bauserver subserver = Bauserver.get(checker.user().getUUID());
                if (subserver != null) subserver.stop();
            }).schedule();
        }

        private void remove() {
            currentCheckers.remove(checker.user().getUUID());
            currentSchems.remove(schematic.getId());
        }
    }
}
