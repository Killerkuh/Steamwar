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

package de.steamwar.schematicsystem.commands.schematiccommand;

import de.steamwar.core.SWPlayer;
import de.steamwar.display.BlockHologram;
import de.steamwar.display.DisplayPanel;
import de.steamwar.display.PanelButton;
import de.steamwar.schematicsystem.SchematicSystem;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SchematicType;
import de.steamwar.sql.SteamwarUser;
import lombok.AllArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.logging.Level;

/**
 * Floating panels to browse schematics: the list on the left, the selected schematic on the right and a turning
 * miniature of it in between. Only its player sees it, as others must not see private schematics.
 */
public class SchematicPanel implements SWPlayer.Component {

    private static final int ROWS = 12;
    private static final int COLUMNS = 2;
    private static final int ENTRIES = ROWS * COLUMNS;
    private static final int MAX_NAME_LENGTH = 17;
    private static final int MAX_TEXT_LENGTH = 24;
    private static final double LIST_WIDTH = 3.2;
    private static final double DETAILS_WIDTH = 1.9;
    private static final double MAX_DISTANCE = 10;

    @AllArgsConstructor
    private enum Sorting {
        NAME(Comparator.comparing(SchematicNode::getName, String.CASE_INSENSITIVE_ORDER)),
        TYPE(Comparator.comparing(node -> node.isDir() ? "" : node.getSchemtype().name())),
        UPDATED(Comparator.comparing(SchematicNode::getLastUpdate).reversed());

        private final Comparator<SchematicNode> comparator;
    }

    /**
     * Closes the panel if it is already open.
     */
    public static void toggle(Player player) {
        SWPlayer swPlayer = SWPlayer.of(player);
        if (swPlayer.hasComponent(SchematicPanel.class)) {
            swPlayer.removeComponent(SchematicPanel.class);
        } else {
            swPlayer.setComponent(new SchematicPanel(player));
        }
    }

    private final Player player;
    private final Location origin;
    /**
     * The opened folders, the current one is the first.
     */
    private final Deque<SchematicNode> folders = new ArrayDeque<>();
    private List<SchematicNode> nodes = List.of();
    private boolean publics;
    private Sorting sorting = Sorting.NAME;
    private int page = 0;

    private SchematicNode selected = null;
    private String previewText = "";
    private boolean previewLoading = false;
    private boolean managing = false;

    private boolean closed = false;
    private DisplayPanel list = null;
    private DisplayPanel details = null;
    private BlockHologram preview = null;

    private SchematicPanel(Player player) {
        this.player = player;
        this.origin = player.getLocation();
        this.publics = SchematicCommandUtils.getUser(player).getId() == 0;
    }

    @Override
    public void onMount(SWPlayer swPlayer) {
        loadNodes();
        openList();
    }

    @Override
    public void onUnmount(SWPlayer swPlayer) {
        closed = true;
        deselect();
        if (list != null) list.close();
    }

    boolean isTooFarAway() {
        return !player.getWorld().equals(origin.getWorld()) || player.getLocation().distanceSquared(origin) > MAX_DISTANCE * MAX_DISTANCE;
    }

    private String parse(String key, Object... params) {
        return SchematicSystem.MESSAGE.parse(key, player, params);
    }

    private PanelButton button(String key, Runnable action) {
        return new PanelButton(() -> parse(key), action);
    }

    private static String shorten(String text, int maxLength) {
        return text.length() <= maxLength ? text : text.substring(0, maxLength - 1) + "…";
    }

    private void openList() {
        DisplayPanel.Builder builder = DisplayPanel.builder(player, DisplayPanel.relativeTo(origin, 1.7, -1.7, 0.2), LIST_WIDTH, player::equals)
                .onlyForOwner()
                .text(() -> parse(publics ? "PANEL_TITLE_PUBLIC" : "PANEL_TITLE"))
                .text(() -> parse("PANEL_PATH", path()));
        for (int row = 0; row < ROWS; row++) {
            PanelButton[] columns = new PanelButton[COLUMNS];
            for (int column = 0; column < COLUMNS; column++) {
                // The first column is filled from top to bottom before the next one
                int slot = column * ROWS + row;
                columns[column] = new PanelButton(() -> entryText(slot), () -> clickEntry(slot));
            }
            builder.buttons(columns);
        }
        list = builder
                .setting(() -> parse("PANEL_PAGE", page + 1, pages()), step -> page = Math.clamp(page + step, 0, pages() - 1))
                .choice(List.of(Sorting.values()), value -> parse("PANEL_SORT_" + value.name()), () -> sorting, this::sortBy)
                .buttons(
                        button("PANEL_BACK", this::openParent),
                        new PanelButton(() -> parse(publics ? "PANEL_OWN" : "PANEL_PUBLIC"), this::togglePublics),
                        button("PANEL_CLOSE", () -> SWPlayer.of(player).removeComponent(SchematicPanel.class))
                )
                .open();
    }

    /**
     * The end of the path, as the current folder is more important than the first one.
     */
    private String path() {
        StringBuilder path = new StringBuilder("/");
        folders.descendingIterator().forEachRemaining(folder -> path.append(folder.getName()).append("/"));
        if (path.length() <= MAX_TEXT_LENGTH) return path.toString();
        return "…" + path.substring(path.length() - MAX_TEXT_LENGTH + 1);
    }

    private int pages() {
        return Math.max(1, Math.ceilDiv(nodes.size(), ENTRIES));
    }

    private SchematicNode entry(int slot) {
        int index = page * ENTRIES + slot;
        return index < nodes.size() ? nodes.get(index) : null;
    }

    private String entryText(int slot) {
        SchematicNode node = entry(slot);
        if (node == null) return slot == 0 ? parse("PANEL_EMPTY") : "";

        String color = node.equals(selected) ? "§a" : "§e";
        String name = shorten(node.getName(), MAX_NAME_LENGTH);
        if (node.isDir()) return parse("UTIL_LIST_DIR") + " " + color + name + "/";

        SchematicType type = node.getSchemtype();
        return (type == SchematicType.Normal ? "" : parse("UTIL_LIST_TYPE", type.getKuerzel()) + " ") + color + name;
    }

    private void clickEntry(int slot) {
        SchematicNode node = entry(slot);
        if (node == null) return;

        if (node.isDir()) {
            folders.push(node);
            page = 0;
            loadNodes();
        } else if (!node.equals(selected)) {
            select(node);
        }
    }

    private void openParent() {
        if (folders.isEmpty()) return;

        folders.pop();
        page = 0;
        loadNodes();
    }

    private void togglePublics() {
        publics = !publics;
        folders.clear();
        page = 0;
        loadNodes();
    }

    private void sortBy(Sorting newSorting) {
        sorting = newSorting;
        page = 0;
        sortNodes();
    }

    private void loadNodes() {
        SteamwarUser user = publics ? SteamwarUser.byId(0) : SteamwarUser.get(player.getUniqueId());
        SchematicNode folder = folders.peek();
        nodes = new ArrayList<>(SchematicNode.list(user, folder == null ? null : folder.getId()));
        nodes.removeIf(node -> node.getName().equals("//copy"));
        sortNodes();
        page = Math.min(page, pages() - 1);
    }

    private void sortNodes() {
        nodes.sort(Comparator.comparing(SchematicNode::isDir).reversed()
                .thenComparing(sorting.comparator)
                .thenComparing(Sorting.NAME.comparator));
    }

    private void select(SchematicNode node) {
        deselect();
        selected = node;
        previewText = parse("PANEL_PREVIEW_LOADING");
        openDetails();
        loadPreview();
    }

    private void deselect() {
        selected = null;
        managing = false;
        if (details != null) details.close();
        if (preview != null) preview.close();
        details = null;
        preview = null;
    }

    private void openDetails() {
        if (details != null) details.close();

        SchematicNode node = selected;
        boolean own = node.getOwner() == SteamwarUser.get(player.getUniqueId()).getId();
        String owner = SteamwarUser.byId(node.getOwner()).getUserName();
        DisplayPanel.Builder builder = DisplayPanel.builder(player, DisplayPanel.relativeTo(origin, 1.5, 1.35, 0.8), DETAILS_WIDTH, player::equals)
                .onlyForOwner()
                .text(() -> parse("PANEL_NAME", shorten(node.getName(), MAX_NAME_LENGTH)))
                .text(() -> parse("UTIL_INFO_TYPE", node.getSchemtype().name()))
                .text(() -> parse("UTIL_INFO_OWNER", owner))
                .text(() -> parse("UTIL_INFO_UPDATED", node.getLastUpdate()))
                .text(() -> previewText);
        if (own && node.getSchemtype().fightType()) {
            builder.toggle(() -> parse("PANEL_COLOR"), node::replaceColor, () -> node.setReplaceColor(!node.replaceColor()));
        }

        PanelButton load = button("PANEL_LOAD", () -> SchematicCommandUtils.loadSchem(player, node, -1));
        if (own) {
            builder.buttons(load, button("PANEL_DOWNLOAD", () -> SchematicCommandUtils.download(player, node)));
        } else {
            builder.buttons(load);
        }
        details = builder
                .buttons(button("PANEL_MANAGE", this::manage), button("PANEL_CLOSE", this::closeDetails))
                .open();
    }

    private void closeDetails() {
        deselect();
        list.update();
    }

    private void manage() {
        managing = true;
        GUI.manage(player, selected);
    }

    /**
     * The schematic may have been renamed, moved or deleted in the inventory.
     */
    void refreshAfterManaging() {
        if (closed || !managing) return;

        loadNodes();
        SchematicNode current = SchematicNode.byId(selected.getId());
        if (current == null) {
            deselect();
        } else {
            selected = current;
            openDetails();
        }
        list.update();
    }

    /**
     * Only one schematic is loaded at a time, no matter how fast the player selects others.
     */
    private void loadPreview() {
        if (previewLoading) return;

        previewLoading = true;
        SchematicNode node = selected;
        Bukkit.getScheduler().runTaskAsynchronously(SchematicSystem.getInstance(), () -> {
            SchematicPreview loaded = tryLoad(node);
            Bukkit.getScheduler().runTask(SchematicSystem.getInstance(), () -> showPreview(node, loaded));
        });
    }

    private static SchematicPreview tryLoad(SchematicNode node) {
        try {
            return SchematicPreview.load(node);
        } catch (Exception e) {
            // Readers throw all kinds of exceptions for broken schematics
            SchematicSystem.getInstance().getLogger().log(Level.WARNING, "Could not load the preview of schematic " + node.getId(), e);
            return null;
        }
    }

    private void showPreview(SchematicNode node, SchematicPreview loaded) {
        previewLoading = false;
        if (closed || selected == null) return;
        if (!node.equals(selected)) {
            loadPreview();
            return;
        }

        if (loaded == null) {
            previewText = parse("PANEL_PREVIEW_FAILED");
        } else {
            previewText = parse("PANEL_PREVIEW_SIZE", loaded.size().x(), loaded.size().y(), loaded.size().z());
            if (preview != null) preview.close();
            preview = BlockHologram.turningOnlyForOwner(player, DisplayPanel.relativeTo(origin, 6, 0.3, 0.4), 2.8, 2.5, loaded.model());
        }
        details.update();
    }
}
