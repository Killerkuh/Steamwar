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

package de.steamwar.towerrun;

import de.steamwar.message.MessageBundleAssertions;
import org.junit.Test;

import java.io.IOException;
import java.util.List;

import static de.steamwar.message.MessageBundle.arg;
import static de.steamwar.message.MessageBundle.number;

public class MessagesTest {

    @Test
    public void messagesAreValid() throws IOException {
        MessageBundleAssertions.assertValid("TowerRun", getClass().getClassLoader(), List.of(
                arg("player", "Test"), number("seconds", 10), arg("time", "10:00")
        ), "de");
    }
}
