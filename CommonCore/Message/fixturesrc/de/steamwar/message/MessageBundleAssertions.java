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
import net.kyori.adventure.text.minimessage.ParsingException;
import net.kyori.adventure.text.minimessage.tag.Inserting;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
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
     * The placeholders need an example value, such as {@code arg("player", "Test")}, which checks their patterns too.
     * A name that stands for different kinds of values needs an example for each of them.
     * The check can't always tell them apart, so prefer separate names.
     * Literal angle brackets have to be escaped, which is {@code \\<} in a .properties file.
     */
    public static void assertValid(String name, ClassLoader classLoader, List<TagResolver> placeholders, String... translations) throws IOException {
        PropertyResourceBundle base = load(name, classLoader);
        List<TagResolver> allowed = new ArrayList<>(placeholders);
        if (base.containsKey(MessageBundle.PREFIX_KEY)) allowed.add(Placeholder.component("prefix", Component.empty()));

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

    private static Set<String> usedPlaceholders(String name, PropertyResourceBundle bundle, String key, List<TagResolver> allowed) {
        String template = bundle.getString(key);
        assertFalse(name + ": " + key + " contains a legacy \u00a7: " + template, template.contains("\u00a7"));

        Set<String> used = new TreeSet<>();
        TagResolver recorder = new TagResolver() {
            @Override
            public Tag resolve(String tag, ArgumentQueue arguments, Context context) {
                if (!has(tag)) return null;
                for (TagResolver placeholder : allowed) {
                    if (!placeholder.has(tag)) continue;
                    arguments.reset();
                    try {
                        Tag result = placeholder instanceof MessageBundle.Choice
                                ? allCases(arguments, context)
                                : withoutValue(placeholder.resolve(tag, arguments, context));
                        if (result == null || arguments.hasNext()) continue;
                        // Translations have to use the same kind of value, not only the same name
                        used.add(tag + " (example " + allowed.indexOf(placeholder) + ")");
                        return result;
                    } catch (ParsingException e) {
                        // Another key can use the same name for another kind of value
                    }
                }
                return null;
            }

            @Override
            public boolean has(String tag) {
                // MessageBundle parses the prefix without any placeholders
                return allowed.stream().anyMatch(resolver -> resolver.has(tag)) && !key.equals(MessageBundle.PREFIX_KEY);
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

    // Example values can contain a <, which must not be mistaken for a broken tag
    private static Tag withoutValue(Tag tag) {
        return tag instanceof Inserting inserting && !inserting.allowsChildren() ? Tag.selfClosingInserting(Component.empty()) : tag;
    }

    private static Tag allCases(ArgumentQueue arguments, Context context) {
        return Tag.selfClosingInserting(Component.textOfChildren(MessageBundle.Choice.cases(arguments, context).values().stream()
                .map(context::deserialize)
                .toArray(Component[]::new)));
    }
}
