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

package de.steamwar.core.worldedit;

import de.steamwar.command.SWCommand;
import de.steamwar.core.CRIUSleepEvent;
import de.steamwar.core.Core;
import de.steamwar.inventory.SWInventory;
import de.steamwar.inventory.SWItem;
import de.steamwar.sql.UserConfig;
import lombok.AllArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.data.type.Light;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.meta.BlockDataMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

public class WorldEditRendererCUIEditor implements Listener {

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        for (Type type : Type.values()) {
            type.settings.forEach(setting -> setting.cache.remove(event.getPlayer()));
        }
    }

    @EventHandler
    public void onCRIUSleep(CRIUSleepEvent event) {
        for (Type type : Type.values()) {
            type.settings.forEach(setting -> setting.cache.clear());
        }
    }


    public enum Type {
        SELECTION("cui_selection", Material.PURPLE_CONCRETE, Width.MEDIUM),
        CLIPBOARD("cui_clipboard", Material.LIME_CONCRETE, Width.SLIM),
        ;

        private final Setting<Material> material;
        private final Setting<Width> width;
        private final Setting<Boolean> lines;
        private final Setting<Boolean> faces;
        private final Setting<Opacity> opacity;
        private final List<Setting<?>> settings;

        Type(String config, Material defaultMaterial, Width defaultWidth) {
            material = new Setting<>(config + "_material", player -> defaultMaterial, value -> isLegacyHidden(value) ? defaultMaterial : Material.valueOf(value));
            width = new Setting<>(config + "_width", player -> defaultWidth, Width::valueOf);
            lines = new Setting<>(config + "_lines", player -> loadDefaultLines(player, config), Boolean::valueOf);
            faces = new Setting<>(config + "_faces", player -> false, Boolean::valueOf);
            opacity = new Setting<>(config + "_opacity", player -> Opacity.LOW, Opacity::valueOf);
            settings = List.of(material, width, lines, faces, opacity);
        }

        /**
         * Hiding used to be done by selecting a barrier as material.
         */
        private static boolean isLegacyHidden(String material) {
            return Material.BARRIER.name().equals(material);
        }

        /**
         * Keeps the lines off for players that had hidden them with a barrier, even after they select another material.
         */
        private static boolean loadDefaultLines(Player player, String config) {
            if (!isLegacyHidden(UserConfig.getConfig(player.getUniqueId(), config + "_material"))) return true;
            UserConfig.updatePlayerConfig(player.getUniqueId(), config + "_lines", Boolean.toString(false));
            return false;
        }

        public Material getMaterial(Player player) {
            return material.get(player);
        }

        public void setMaterial(Player player, Material material) {
            this.material.set(player, material);
        }

        public Width getWidth(Player player) {
            return width.get(player);
        }

        public void setWidth(Player player, Width width) {
            this.width.set(player, width);
        }

        public boolean hasLines(Player player) {
            return lines.get(player);
        }

        public void setLines(Player player, boolean lines) {
            this.lines.set(player, lines);
        }

        public boolean hasFaces(Player player) {
            return faces.get(player);
        }

        public void setFaces(Player player, boolean faces) {
            this.faces.set(player, faces);
        }

        public Opacity getOpacity(Player player) {
            return opacity.get(player);
        }

        public void setOpacity(Player player, Opacity opacity) {
            this.opacity.set(player, opacity);
        }
    }

    @RequiredArgsConstructor
    private static class Setting<T> {

        private final Map<Player, T> cache = new HashMap<>();

        private final String config;
        private final Function<Player, T> defaultValue;
        private final Function<String, T> parser;

        private T get(Player player) {
            return cache.computeIfAbsent(player, p -> {
                String value = UserConfig.getConfig(p.getUniqueId(), config);
                return value == null ? defaultValue.apply(p) : parser.apply(value);
            });
        }

        private void set(Player player, T value) {
            cache.put(player, value);
            UserConfig.updatePlayerConfig(player.getUniqueId(), config, value.toString());
        }
    }

    @AllArgsConstructor
    public enum Opacity {
        MINIMAL(10),
        LOW(20),
        MEDIUM(35),
        HIGH(50),
        MAXIMAL(75);

        public final int percent;

        public int alpha() {
            return percent * 255 / 100;
        }
    }

    @AllArgsConstructor
    public enum Width {
        HUGE(15, "WORLDEDIT_CUI_WIDTH_HUGE", 1 / 8f),
        LARGE(8, "WORLDEDIT_CUI_WIDTH_LARGE", 1 / 16f),
        MEDIUM(4, "WORLDEDIT_CUI_WIDTH_MEDIUM", 1 / 32f),
        SLIM(0, "WORLDEDIT_CUI_WIDTH_SLIM", 1 / 64f);

        public final int lightLevel;
        public final String name;
        public final float width;
    }

    private static Command command = null;

    public WorldEditRendererCUIEditor() {
        Bukkit.getPluginManager().registerEvents(this, Core.getInstance());
        command = new Command();
    }

    public static void open(Player player, boolean steamEditWand) {
        if (command == null) return;
        command.cuiEditor(player, steamEditWand);
    }

    private static class Command extends SWCommand {

        public Command() {
            super("cui");
        }

        @Register
        public void cuiEditor(Player player) {
            cuiEditor(player, false);
        }

        public void cuiEditor(Player player, boolean steamEditWand) {
            boolean tools = SteamEdit.isInitialized() && steamEditWand;
            SWInventory inv = new SWInventory(player, 9 * (tools ? 3 : 2), Core.MESSAGE.parse("WORLDEDIT_CUI_TITLE", player));
            setElement(inv, player, steamEditWand, 0, "WORLDEDIT_CUI_SELECTION", Type.SELECTION);
            setElement(inv, player, steamEditWand, 9, "WORLDEDIT_CUI_CLIPBOARD", Type.CLIPBOARD);
            if (tools) {
                inv.setItem(20, new SWItem(Material.PAPER, "WORLDEDIT_CUI_TOOL_COPY").setLore("WORLDEDIT_CUI_TOOL_COPY_LORE").translate(player, Core.MESSAGE).getItemStack(), click -> {
                    player.performCommand("/copy");
                });
                inv.setItem(21, new SWItem(Material.GRASS_BLOCK, "WORLDEDIT_CUI_TOOL_PASTE").setLore("WORLDEDIT_CUI_TOOL_PASTE_LORE_1", "WORLDEDIT_CUI_TOOL_PASTE_LORE_2", "WORLDEDIT_CUI_TOOL_PASTE_LORE_3").translate(player, Core.MESSAGE).getItemStack(), click -> {
                    if (click == ClickType.DROP) {
                        player.performCommand("/paste -o");
                    } else if (click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT) {
                        player.performCommand("/paste -s");
                    } else if (click == ClickType.LEFT || click == ClickType.RIGHT) {
                        player.performCommand("/paste");
                    }
                });
                inv.setItem(23, new SWItem(Material.STRUCTURE_VOID, "WORLDEDIT_CUI_TOOL_SOON").translate(player, Core.MESSAGE).getItemStack(), click -> {});
                inv.setItem(24, new SWItem(Material.STRUCTURE_VOID, "WORLDEDIT_CUI_TOOL_SOON").translate(player, Core.MESSAGE).getItemStack(), click -> {});
            }
            inv.open();
        }

        private void setElement(SWInventory inv, Player player, boolean steamEditWand, int index, String uiName, Type type) {
            Material material = type.getMaterial(player);
            Width width = type.getWidth(player);

            inv.setItem(index, new SWItem(material, Core.MESSAGE.parse("WORLDEDIT_CUI_MATERIAL_NAME", player, Core.MESSAGE.parse(uiName, player)), Arrays.asList(Core.MESSAGE.parse("WORLDEDIT_CUI_MATERIAL_CLICK", player)), false, click -> {
                cuiMaterial(player, steamEditWand, uiName, type, material);
            }));

            List<String> lore = new ArrayList<>();
            lore.add(Core.MESSAGE.parse("WORLDEDIT_CUI_WIDTH_CLICK", player));
            lore.add("");
            for (Width value : Width.values()) {
                if (value == width) {
                    lore.add(Core.MESSAGE.parse("WORLDEDIT_CUI_WIDTH_LORE_SELECTED", player, Core.MESSAGE.parse(value.name, player)));
                } else {
                    lore.add(Core.MESSAGE.parse("WORLDEDIT_CUI_WIDTH_LORE", player, Core.MESSAGE.parse(value.name, player)));
                }
            }
            SWItem lightItem = new SWItem(Material.LIGHT, Core.MESSAGE.parse("WORLDEDIT_CUI_WIDTH_NAME", player, Core.MESSAGE.parse(uiName, player)), lore, false, click -> {
                type.setWidth(player, Width.values()[(width.ordinal() + 1) % Width.values().length]);
                setElement(inv, player, steamEditWand, index, uiName, type);
            });
            ItemMeta itemMeta = lightItem.getItemMeta();
            Light light = (Light) Material.LIGHT.createBlockData();
            light.setLevel(width.lightLevel);
            ((BlockDataMeta) itemMeta).setBlockData(light);
            lightItem.setItemMeta(itemMeta);
            inv.setItem(index + 3, lightItem);

            setToggle(inv, player, index + 2, "WORLDEDIT_CUI_LINES_NAME", uiName, type.hasLines(player), lines -> type.setLines(player, lines));
            setToggle(inv, player, index + 5, "WORLDEDIT_CUI_FACES_NAME", uiName, type.hasFaces(player), faces -> type.setFaces(player, faces));
            setOpacity(inv, player, index + 6, uiName, type);
        }

        private void setToggle(SWInventory inv, Player player, int index, String name, String uiName, boolean enabled, Consumer<Boolean> setter) {
            List<String> lore = List.of(
                    Core.MESSAGE.parse(enabled ? "WORLDEDIT_CUI_TOGGLE_ON" : "WORLDEDIT_CUI_TOGGLE_OFF", player),
                    "",
                    Core.MESSAGE.parse("WORLDEDIT_CUI_WIDTH_CLICK", player)
            );
            inv.setItem(index, new SWItem(enabled ? Material.LIME_DYE : Material.GRAY_DYE, Core.MESSAGE.parse(name, player, Core.MESSAGE.parse(uiName, player)), lore, false, click -> {
                setter.accept(!enabled);
                setToggle(inv, player, index, name, uiName, !enabled, setter);
            }));
        }

        private void setOpacity(SWInventory inv, Player player, int index, String uiName, Type type) {
            Opacity opacity = type.getOpacity(player);

            List<String> lore = new ArrayList<>();
            lore.add(Core.MESSAGE.parse("WORLDEDIT_CUI_WIDTH_CLICK", player));
            lore.add("");
            for (Opacity value : Opacity.values()) {
                lore.add(Core.MESSAGE.parse(value == opacity ? "WORLDEDIT_CUI_WIDTH_LORE_SELECTED" : "WORLDEDIT_CUI_WIDTH_LORE", player, value.percent + "%"));
            }
            inv.setItem(index, new SWItem(Material.GLASS, Core.MESSAGE.parse("WORLDEDIT_CUI_OPACITY_NAME", player, Core.MESSAGE.parse(uiName, player)), lore, false, click -> {
                type.setOpacity(player, Opacity.values()[(opacity.ordinal() + 1) % Opacity.values().length]);
                setOpacity(inv, player, index, uiName, type);
            }));
        }

        private final Material[] materials = {Material.WHITE_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.GRAY_CONCRETE, Material.BLACK_CONCRETE, Material.BROWN_CONCRETE, Material.RED_CONCRETE, Material.ORANGE_CONCRETE, Material.YELLOW_CONCRETE, Material.LIME_CONCRETE, Material.GREEN_CONCRETE, Material.CYAN_CONCRETE, Material.LIGHT_BLUE_CONCRETE, Material.BLUE_CONCRETE, Material.PURPLE_CONCRETE, Material.MAGENTA_CONCRETE, Material.PINK_CONCRETE};

        private void cuiMaterial(Player player, boolean steamEditWand, String subMenu, Type type, Material currentSelection) {
            SWInventory inv = new SWInventory(player, 9 * 2, Core.MESSAGE.parse("WORLDEDIT_CUI_TITLE_SUBMENU", player, Core.MESSAGE.parse(subMenu, player)));
            for (int i = 0; i < materials.length; i++) {
                Material material = materials[i];
                inv.setItem(i, new SWItem(material, "", Collections.emptyList(), material == currentSelection, click -> {
                    type.setMaterial(player, material);
                    cuiEditor(player, steamEditWand);
                }));
            }
            inv.open();
        }
    }
}
