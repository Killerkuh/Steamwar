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
package de.steamwar.velocitycore;

import de.steamwar.linkage.EventMode;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.LinkedTimer;
import de.steamwar.messages.Chatter;
import de.steamwar.messages.Message;
import de.steamwar.sql.SchematicLock;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SchematicType;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.velocitycore.discord.DiscordBot;
import de.steamwar.velocitycore.discord.DiscordConfig;
import de.steamwar.velocitycore.discord.channels.ChecklistChannel;
import de.steamwar.velocitycore.discord.util.DiscordAlert;

import java.awt.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * Posts every new lock to the checkers and tells the owner about hard ones. Game servers only store locks in the
 * database, so those set while the proxy or Discord was offline are announced as soon as both are back.
 */
@Linked
@EventMode(false)
public class LockAnnouncer {

    private static final AtomicBoolean announcing = new AtomicBoolean();

    @LinkedTimer(delay = 10, period = 10, unit = LinkedTimer.Unit.SECONDS)
    private static void announceLocks() {
        DiscordBot bot = DiscordBot.getInstance();
        ChecklistChannel channel = bot == null ? null : bot.getChecklistChannel();
        // Discord is still starting or failed to start
        if (channel == null && DiscordConfig.load() != null) return;

        // Discord can take longer than the time between two runs
        if (!announcing.compareAndSet(false, true)) return;
        try {
            for (SchematicLock lock : SchematicLock.getUnannounced()) {
                announce(lock, channel);
            }
        } finally {
            announcing.set(false);
        }
    }

    private static void announce(SchematicLock lock, ChecklistChannel channel) {
        SchematicNode node = SchematicNode.byId(lock.getNodeId());
        if (node == null) return;

        if (channel != null) {
            try {
                channel.announce(lock, node);
            } catch (RuntimeException e) {
                VelocityCore.getLogger().log(Level.WARNING, "Could not post schematic lock " + lock.getId().getValue() + ", trying again", e);
                return;
            }
        }
        lock.setAnnounced(true);
        if (lock.getHard()) informOwner(lock, node);
    }

    private static void informOwner(SchematicLock lock, SchematicNode node) {
        SchematicType type = lock.getType();
        if (type != null && type.hasCheck()) {
            // The owner can already have withdrawn it
            if (node.getApprovalState() != SchematicNode.ApprovalState.QUEUED_HARD) return;
            alert(node, new Message("CHECK_LOCKED", node.getName()), new Message("DC_SCHEM_LOCKED", node.getName()));
        } else {
            alert(node, new Message("CHECK_UNAVAILABLE", node.getName(), lock.getReason()), new Message("DC_SCHEM_UNAVAILABLE", node.getName(), lock.getReason()));
        }
    }

    private static void alert(SchematicNode node, Message chat, Message discord) {
        Chatter owner = Chatter.of(SteamwarUser.byId(node.getOwner()));
        owner.withPlayerOrOffline(
                player -> owner.system(chat),
                () -> DiscordAlert.send(owner, Color.RED, new Message("DC_TITLE_SCHEMINFO"), discord, false)
        );
    }
}
