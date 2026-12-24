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
import net.kyori.adventure.text.ComponentIteratorFlag;
import net.kyori.adventure.text.ComponentIteratorType;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.minimessage.Context;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import java.io.IOException;
import java.io.InputStream;
import java.util.EnumSet;
import java.util.PropertyResourceBundle;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.*;

/**
 * Checks the .properties files of a {@link MessageBundle}, to be called from a test of the module they belong to
 */
public final class MessageBundleAssertions {

    private MessageBundleAssertions() {
    }

    /**
     * Asserts that all templates only use tags known to {@link MessageBundle} and the given placeholders, and that
     * translations only contain keys of the base file and use the same placeholders.
     * Literal angle brackets have to be escaped, which is {@code \\<} in a .properties file.
     */
    public static void assertValid(String name, ClassLoader classLoader, Set<String> placeholders, String... translations) throws IOException {
        PropertyResourceBundle base = load(name, classLoader);
        Set<String> allowed = new TreeSet<>(placeholders);
        if (base.containsKey(MessageBundle.PREFIX_KEY)) allowed.add("prefix");

        base.keySet().forEach(key -> usedPlaceholders(name, base, key, allowed));

        for (String translation : translations) {
            String translatedName = name + "_" + translation;
            PropertyResourceBundle translated = load(translatedName, classLoader);
            for (String key : translated.keySet()) {
                assertTrue(translatedName + ": " + key + " is missing in the base file", base.containsKey(key));
                assertEquals(translatedName + ": " + key + " uses other placeholders than the base file",
                        usedPlaceholders(name, base, key, allowed), usedPlaceholders(translatedName, translated, key, allowed));
            }
        }
    }

    private static PropertyResourceBundle load(String name, ClassLoader classLoader) throws IOException {
        String file = name.replace('.', '/') + ".properties";
        try (InputStream stream = classLoader.getResourceAsStream(file)) {
            assertNotNull(file + " not found", stream);
            return new PropertyResourceBundle(stream);
        }
    }

    private static Set<String> usedPlaceholders(String name, PropertyResourceBundle bundle, String key, Set<String> allowed) {
        String template = bundle.getString(key);
        assertFalse(name + ": " + key + " contains a legacy \u00a7: " + template, template.contains("\u00a7"));

        Set<String> used = new TreeSet<>();
        TagResolver recorder = new TagResolver() {
            @Override
            public Tag resolve(String tag, ArgumentQueue arguments, Context context) {
                if (!has(tag) || arguments.hasNext()) return null;
                used.add(tag);
                // Placeholder.styling is closed like a color, the prefix can't be
                return tag.equals("prefix") ? Tag.selfClosingInserting(Component.empty()) : Tag.styling();
            }

            @Override
            public boolean has(String tag) {
                // MessageBundle parses the prefix without any placeholders
                return allowed.contains(tag) && !key.equals(MessageBundle.PREFIX_KEY);
            }
        };

        Component message = MiniMessage.builder()
                .tags(TagResolver.resolver(TagResolver.standard(), MessageBundle.COLORS, recorder))
                .build()
                .deserialize(template.replace("\\\\", "").replace("\\<", ""));
        // MiniMessage keeps tags it can't resolve as text, the flags include hover texts
        for (Component part : message.iterable(ComponentIteratorType.DEPTH_FIRST, EnumSet.allOf(ComponentIteratorFlag.class))) {
            assertFalse(name + ": " + key + " contains an unknown or broken tag: " + template,
                    part instanceof TextComponent text && text.content().contains("<"));
        }
        return used;
    }
}
