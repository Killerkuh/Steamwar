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

package de.steamwar.message;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.Test;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

import static de.steamwar.message.MessageBundle.arg;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class MessageBundleTest {

    private final MessageBundle messages = new MessageBundle("Valid", getClass().getClassLoader());

    @Test
    public void insertsPrefixWithoutColoringTheText() {
        assertEquals(
                MiniMessage.miniMessage().deserialize("<yellow>Test</yellow> <gray>Hello <yellow>Lixfel").compact(),
                messages.parse("GREETING", Locale.ENGLISH, arg("player", "Lixfel")).compact()
        );
    }

    @Test
    public void insertsOnlyComponentsWithStyle() {
        assertEquals("Test Hello <red>Evil", plain(messages.parse("GREETING", Locale.ENGLISH, arg("player", "<red>Evil"))));
        assertEquals(
                MiniMessage.miniMessage().deserialize("<yellow>Test</yellow> <gray>Hello <red>Lixfel").compact(),
                messages.parse("GREETING", Locale.ENGLISH, arg("player", Component.text("Lixfel", NamedTextColor.RED))).compact()
        );
    }

    @Test
    public void usesBaseFileInsteadOfDefaultLocale() {
        Locale defaultLocale = Locale.getDefault();
        Locale.setDefault(Locale.GERMANY);
        try {
            assertEquals("Test Hello ", plain(messages.parse("GREETING", Locale.ENGLISH, arg("player", ""))));
            assertEquals("Test Hallo ", plain(messages.parse("GREETING", Locale.GERMANY, arg("player", ""))));
        } finally {
            Locale.setDefault(defaultLocale);
        }
    }

    @Test
    public void assertionsFindBrokenTemplates() throws IOException {
        assertValid("de");
        assertInvalid("legacy", "contains a legacy");
        assertInvalid("tag", "unknown or broken tag");
        assertInvalid("placeholder", "uses other placeholders");
        assertInvalid("key", "missing in the base file");
    }

    private void assertInvalid(String translation, String expectedError) {
        String error = assertThrows(translation, AssertionError.class, () -> assertValid(translation)).getMessage();
        assertTrue(error, error.contains(expectedError));
    }

    private void assertValid(String translation) throws IOException {
        MessageBundleAssertions.assertValid("Valid", getClass().getClassLoader(), Set.of("player"), translation);
    }

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }
}
