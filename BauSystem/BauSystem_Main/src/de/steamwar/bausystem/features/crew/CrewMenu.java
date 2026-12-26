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

package de.steamwar.bausystem.features.crew;

import de.steamwar.bausystem.BauSystem;
import de.steamwar.core.SWPlayer;
import de.steamwar.inventory.SWAnvilInv;
import de.steamwar.inventory.SWInventory;
import de.steamwar.inventory.SWItem;
import de.steamwar.inventory.SWListInv;
import de.steamwar.inventory.SchematicSelector;
import lombok.RequiredArgsConstructor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.ObjIntConsumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Everything around the recipe which is not done by clicking on blocks.
 */
@RequiredArgsConstructor
class CrewMenu {

    private static final int MAX_BOTS = 16;
    private static final String NUMBER = "\\d{1,6}";
    private static final String ANY_NUMBER = "-?" + NUMBER;

    private final CrewCommand command;

    void open(Player player) {
        Optional<CrewRecorder> opened = SWPlayer.of(player).getComponent(CrewRecorder.class);
        if (opened.isEmpty()) {
            new SchematicSelector(player, SchematicSelector.selectSchematic(), node -> {
                player.closeInventory();
                command.open(player, node);
            }).open();
            return;
        }

        CrewRecorder recorder = opened.get();
        CrewRecipe recipe = recorder.getRecipe();
        SWInventory inv = new SWInventory(player, 18, parse("CREW_MENU_TITLE", player));
        for (Stage stage : Stage.values()) {
            String name = parse("CREW_STAGE_" + stage.name(), player);
            List<String> lore = List.of(parse("CREW_STAGE_" + stage.name() + "_HINT", player));
            inv.setItem(stage.ordinal(), new SWItem(stage.getIcon(), name, Lore.split(lore), stage == recorder.getStage(), click -> {
                player.closeInventory();
                recorder.setStage(stage);
            }));
        }
        toggle(inv, 4, recipe.isDisabled() ? Material.RED_DYE : Material.LIME_DYE, recipe.isDisabled() ? "CREW_MENU_DISABLED" : "CREW_MENU_ENABLED", player, recipe.isDisabled(), isDisabled -> {
            recipe.setDisabled(isDisabled);
            recorder.save();
            open(player);
        });
        button(inv, 5, Material.DISPENSER, "CREW_MENU_CANNONS", player, () -> openCannons(player, recorder));
        button(inv, 6, Material.CLOCK, "CREW_MENU_AUTO", player, recorder::toggleAutomatic);
        Shot shot = recorder.getShot();
        if (shot != null) {
            button(inv, 7, Material.BARRIER, "CREW_TOOL_CANCEL", player, recorder::cancelShot);
            toggle(inv, 8, Material.TNT_MINECART, "CREW_MENU_VOLATILE", player, shot.isVolatile(), isVolatile -> {
                shot.setVolatile(isVolatile);
                open(player);
            });
        }

        if (shot != null) button(inv, 15, Material.LIME_DYE, "CREW_TOOL_SAVE", player, recorder::saveShot);

        button(inv, 9, Material.CHEST, "CREW_MENU_CHEST", player, () -> command.chest(player));
        button(inv, 10, Material.ARMOR_STAND, "CREW_MENU_POST", player, () -> command.post(player));
        inv.setItem(11, new SWItem(Material.PLAYER_HEAD, parse("CREW_MENU_MAXBOTS", player, recipe.getMaxBots()), click -> {
            int maxBots = recipe.getMaxBots() + (click.isRightClick() ? -1 : 1);
            if (maxBots >= 1 && maxBots <= MAX_BOTS) command.maxBots(player, maxBots);
            open(player);
        }));
        button(inv, 12, Material.HOPPER, "CREW_MENU_FIND_CHESTS", player, () -> recorder.getSession().addChests());
        button(inv, 13, Material.SPYGLASS, "CREW_MENU_SHOW", player, () -> {
            recorder.setVisible(true);
            open(player);
        });
        button(inv, 14, Material.GLASS, "CREW_MENU_HIDE", player, () -> {
            recorder.setVisible(false);
            open(player);
        });
        button(inv, 16, Material.STRUCTURE_BLOCK, "CREW_MENU_RESET", player, () -> command.reset(player));
        button(inv, 17, Material.BARRIER, "CREW_MENU_CLOSE", player, () -> command.close(player));
        inv.open();
    }

    private void openCannons(Player player, CrewRecorder recorder) {
        List<SWListInv.SWListEntry<Cannon>> entries = recorder.getRecipe().getCannons().stream()
                .sorted(Comparator.comparing(Cannon::getName, CrewRecipe.BY_NAME))
                .map(cannon -> new SWListInv.SWListEntry<>(new SWItem(cannon.getTrigger() == null ? Material.CLOCK : Material.DISPENSER, "§e" + cannon.getName()), cannon))
                .toList();
        new SWListInv<>(player, parse("CREW_MENU_CANNONS", player), entries, (click, cannon) -> {
            player.closeInventory();
            recorder.open(cannon);
        }).open();
    }

    /**
     * Opens the settings of the current cannon.
     */
    void openCannon(Player player, CrewRecorder recorder) {
        Cannon cannon = recorder.getCannon();
        // Somebody else may have removed it
        if (cannon == null) return;

        Runnable menu = () -> openCannon(player, recorder);
        SWInventory inv = new SWInventory(player, 18, cannon.getName());
        if (recorder.getShot() == null) {
            button(inv, 0, Material.LIME_DYE, "CREW_MENU_NEW", player, () -> recorder.record(null));
        } else {
            button(inv, 0, Material.LIME_DYE, "CREW_TOOL_SAVE", player, recorder::saveShot);
        }
        number(inv, 3, Material.CLOCK, "CREW_MENU_RELOAD", player, cannon.getTimeout(), menu, ticks -> {
            cannon.setTimeout(ticks);
            recorder.save();
        });
        button(inv, 1, Material.TNT, "CREW_MENU_MODES", player, () -> openModes(player, recorder, cannon));
        triggerWait(inv, player, recorder, cannon, menu);
        rename(inv, 4, player, recorder, cannon.getName(), menu, name -> recorder.getRecipe().rename(cannon, name));
        if (cannon.getTrigger() == null && recorder.getShot() == null) {
            button(inv, 5, Material.CYAN_STAINED_GLASS, "CREW_MENU_MARKER", player, () -> recorder.chooseMarker(() -> reopen(player, menu)));
        }
        CrewRecipe recipe = recorder.getRecipe();
        forAll(inv, 9, Material.TNT, "CREW_MENU_SHOTS_HARD", "CREW_MENU_SHOTS", NUMBER, player, recorder, menu, mode -> recipe.getShotLimit(mode, "SHOTS HARD"), (mode, shots) -> recipe.setShotLimit(mode, "SHOTS HARD", shots));
        forAll(inv, 10, Material.GUNPOWDER, "CREW_MENU_SHOTS_SOFT", "CREW_MENU_SHOTS", NUMBER, player, recorder, menu, mode -> recipe.getShotLimit(mode, "SHOTS SOFT"), (mode, shots) -> recipe.setShotLimit(mode, "SHOTS SOFT", shots));
        forAll(inv, 11, Material.GOLD_INGOT, "CREW_MENU_PRIORITY_SHOT", "CREW_MENU_PRIORITY", ANY_NUMBER, player, recorder, menu, Mode::getPriority, Mode::setPriority);
        forAll(inv, 12, Material.SPYGLASS, "CREW_MENU_PRIORITY_CHECK", "CREW_MENU_PRIORITY", ANY_NUMBER, player, recorder, menu, Mode::getCheckPriority, Mode::setCheckPriority);
        button(inv, 7, Material.LAVA_BUCKET, "CREW_MENU_REMOVE", player, () -> {
            if (recorder.getCannon() == cannon) recorder.removeCannon();
        });
        button(inv, 8, Material.ARROW, "CREW_MENU_LEAVE", player, () -> recorder.select(null));
        inv.open();
    }

    /**
     * Before the cannon is fired, for the current shot, the shown mode, or all of them.
     */
    private void triggerWait(SWInventory inv, Player player, CrewRecorder recorder, Cannon cannon, Runnable menu) {
        Shot shot = recorder.getShot();
        if (shot != null) {
            if (cannon.getTrigger() == null) return;
            number(inv, 2, Material.REPEATER, "CREW_MENU_TRIGGER_WAIT", player, shot.getBeforeTrigger() == null ? 0 : shot.getBeforeTrigger(), menu, shot::setBeforeTrigger);
            return;
        }

        List<RecipeFile> files = cannon.getModes().stream()
                .filter(mode -> mode.getTrigger() != null && (recorder.getShownMode() == null || mode == recorder.getShownMode()))
                .map(Mode::getFile)
                .toList();
        if (files.isEmpty()) return;

        number(inv, 2, Material.REPEATER, recorder.getShownMode() == null ? "CREW_MENU_TRIGGER_WAIT_ALL" : "CREW_MENU_TRIGGER_WAIT", player, files.getFirst().getWaitBeforeTrigger(), menu, ticks -> {
            files.forEach(file -> file.waitBeforeTrigger(ticks));
            recorder.save();
        });
    }

    /**
     * Opens the settings of a block which is clicked repeatedly for the current shot.
     */
    void openRepeated(Player player, CrewRecorder recorder, Position position) {
        Cannon cannon = recorder.getCannon();
        Shot shot = recorder.getShot();
        if (cannon == null || shot == null || !recorder.getSession().repeated(cannon).containsKey(position)) return;

        SWInventory inv = new SWInventory(player, 9, parse("CREW_MENU_REPEATED", player));
        number(inv, 0, Material.CLOCK, "CREW_MENU_INTERVAL", player, recorder.getSession().repeated(cannon).get(position).ticks(), () -> openRepeated(player, recorder, position), ticks -> recorder.setInterval(shot, position, ticks));
        button(inv, 8, Material.LAVA_BUCKET, "CREW_MENU_REMOVE", player, () -> {
            shot.removeRepeated(position);
            recorder.getSession().refresh();
        });
        inv.open();
    }

    private void openModes(Player player, CrewRecorder recorder, Cannon cannon) {
        List<SWListInv.SWListEntry<Mode>> entries = new ArrayList<>();
        entries.add(new SWListInv.SWListEntry<>(new SWItem(Material.SPYGLASS, parse("CREW_MENU_ALL_MODES", player)), null));
        for (Mode mode : cannon.getModes().stream().sorted(Comparator.comparing(Mode::getName, CrewRecipe.BY_NAME)).toList()) {
            List<String> lore = new ArrayList<>(mode.getStates().values().stream().map(state -> "§7" + state).toList());
            lore.add(parse("CREW_MENU_PRIORITY_SHOT", player, mode.getPriority()));
            Mode.SHOT_LIMITS.forEach(command -> lore.add(parse("CREW_MENU_" + command.replace(' ', '_'), player, recorder.getRecipe().getShotLimit(mode, command))));
            if (mode.isVolatile()) lore.add(parse("CREW_MENU_VOLATILE", player));
            lore.addAll(links(player, recorder, mode));
            lore.add(parse("CREW_MENU_MODE_HINT", player));
            entries.add(new SWListInv.SWListEntry<>(new SWItem(mode.isVolatile() ? Material.TNT_MINECART : Material.TNT, "§e" + mode.getName(), Lore.split(lore), false, null), mode));
        }
        new SWListInv<>(player, parse("CREW_MENU_MODES", player), entries, (click, mode) -> {
            player.closeInventory();
            recorder.showMode(mode);
            if (mode != null) openMode(player, recorder, mode);
        }).open();
    }

    /**
     * Opens when a mode of the current cannon can be used.
     */
    void openMode(Player player, CrewRecorder recorder, Mode mode) {
        Cannon cannon = recorder.getCannon();
        if (cannon == null || !cannon.getModes().contains(mode)) return;

        Runnable menu = () -> openMode(player, recorder, mode);
        SWInventory inv = new SWInventory(player, 18, mode.getName());
        button(inv, 0, Material.WRITABLE_BOOK, "CREW_MENU_EDIT", player, () -> recorder.record(mode));
        button(inv, 7, Material.LIME_DYE, "CREW_MENU_COPY", player, () -> recorder.recordCopy(mode));
        limit(inv, 1, Material.CLOCK, "START", player, recorder, mode, menu);
        limit(inv, 2, Material.CLOCK, "END", player, recorder, mode, menu);
        shots(inv, 9, Material.TNT, "SHOTS HARD", player, recorder, mode, menu);
        shots(inv, 10, Material.GUNPOWDER, "SHOTS SOFT", player, recorder, mode, menu);
        priority(inv, 11, Material.GOLD_INGOT, "CREW_MENU_PRIORITY_SHOT", player, recorder, mode.getPriority(), menu, mode::setPriority);
        priority(inv, 12, Material.SPYGLASS, "CREW_MENU_PRIORITY_CHECK", player, recorder, mode.getCheckPriority(), menu, mode::setCheckPriority);
        toggle(inv, 3, Material.PLAYER_HEAD, "CREW_MENU_MAY_MISS", player, mode.mayMiss(), mayMiss -> {
            mode.setMayMiss(mayMiss);
            recorder.save();
            menu.run();
        });
        toggle(inv, 4, Material.TNT_MINECART, "CREW_MENU_VOLATILE", player, mode.isVolatile(), isVolatile -> {
            mode.setVolatile(isVolatile);
            recorder.save();
            menu.run();
        });
        button(inv, 5, Material.REPEATER, "CREW_MENU_STEPS", player, () -> openSteps(player, recorder, mode.getFile()));
        List<String> links = new ArrayList<>(List.of(parse("CREW_MENU_LINK_HINT", player)));
        links.addAll(links(player, recorder, mode));
        inv.setItem(13, new SWItem(Material.LEAD, parse("CREW_MENU_LINK", player), Lore.split(links), mode.getLink() != null, click -> {
            player.closeInventory();
            openLinks(player, recorder, mode);
        }));
        rename(inv, 6, player, recorder, mode.getName(), menu, name -> recorder.getCannon() != null && recorder.getRecipe().rename(recorder.getCannon(), mode, name));
        button(inv, 8, Material.LAVA_BUCKET, "CREW_MENU_REMOVE", player, () -> {
            recorder.getRecipe().remove(cannon, mode);
            recorder.save();
            openModes(player, recorder, cannon);
        });
        inv.open();
    }

    /**
     * @return a line for every other mode with the same shot limits
     */
    private static List<String> links(Player player, CrewRecorder recorder, Mode mode) {
        return recorder.getRecipe().getLinked(mode).stream()
                .filter(other -> other != mode)
                .map(Mode::getFullName)
                .sorted(CrewRecipe.BY_NAME)
                .map(name -> parse("CREW_MENU_LINKED", player, name))
                .toList();
    }

    /**
     * Opens all other modes of all cannons to choose which ones have the same shot limits.
     */
    private void openLinks(Player player, CrewRecorder recorder, Mode mode) {
        List<SWListInv.SWListEntry<Mode>> entries = new ArrayList<>();
        entries.add(new SWListInv.SWListEntry<>(new SWItem(Material.ARROW, parse("CREW_MENU_BACK", player)), null));
        List<Mode> linked = recorder.getRecipe().getLinked(mode);
        recorder.getRecipe().modes().filter(other -> other != mode).sorted(Comparator.comparing(Mode::getFullName, CrewRecipe.BY_NAME)).forEach(other -> {
            boolean isLinked = linked.contains(other);
            List<String> lore = List.of(parse(isLinked ? "CREW_MENU_UNLINK_HINT" : "CREW_MENU_LINK_WITH_HINT", player));
            entries.add(new SWListInv.SWListEntry<>(new SWItem(isLinked ? Material.LEAD : Material.TNT, "§e" + other.getFullName(), Lore.split(lore), isLinked, null), other));
        });
        new SWListInv<>(player, parse("CREW_MENU_LINK", player), entries, (click, other) -> {
            if (other == null) {
                player.closeInventory();
                openMode(player, recorder, mode);
                return;
            }
            recorder.getRecipe().toggleLink(mode, other);
            recorder.save();
            openLinks(player, recorder, mode);
        }).open();
    }

    /**
     * @param callback returns whether the name can be used
     */
    private void rename(SWInventory inv, int slot, Player player, CrewRecorder recorder, String current, Runnable menu, Predicate<String> callback) {
        button(inv, slot, Material.NAME_TAG, "CREW_MENU_RENAME", player, () -> {
            SWAnvilInv anvil = new SWAnvilInv(player, parse("CREW_MENU_NAME", player), current);
            anvil.setItem(Material.NAME_TAG);
            anvil.setCallback(text -> {
                reopen(player, menu);
                String name = text.trim();
                if (!callback.test(name)) {
                    recorder.message("CREW_NAME_INVALID");
                    return;
                }
                recorder.message("CREW_RENAMED", current, name);
                recorder.save();
            });
            anvil.open();
        });
    }

    private void limit(SWInventory inv, int slot, Material icon, String command, Player player, CrewRecorder recorder, Mode mode, Runnable menu) {
        number(inv, slot, icon, "CREW_MENU_" + command, player, mode.getLimit(command), menu, ticks -> {
            mode.setLimit(command, ticks);
            recorder.save();
        });
    }

    private void shots(SWInventory inv, int slot, Material icon, String command, Player player, CrewRecorder recorder, Mode mode, Runnable menu) {
        int current = recorder.getRecipe().getShotLimit(mode, command);
        described(inv, slot, icon, "CREW_MENU_" + command.replace(' ', '_'), player, current, current > 0, () -> openNumber(player, "CREW_MENU_SHOTS", NUMBER, current, menu, shots -> {
            recorder.getRecipe().setShotLimit(mode, command, shots);
            recorder.save();
        }));
    }

    /**
     * Shows a value of all modes of the current cannon, as a range if they are different, and changes it in all of them.
     */
    private void forAll(SWInventory inv, int slot, Material icon, String name, String title, String allowed, Player player, CrewRecorder recorder, Runnable menu, ToIntFunction<Mode> current, ObjIntConsumer<Mode> callback) {
        Cannon cannon = recorder.getCannon();
        if (cannon.getModes().isEmpty()) return;

        IntSummaryStatistics values = cannon.getModes().stream().mapToInt(current).summaryStatistics();
        String shown = values.getMin() == values.getMax() ? String.valueOf(values.getMin()) : values.getMin() + " .. " + values.getMax();
        List<String> lore = List.of(parse(name + "_HINT", player), parse("CREW_MENU_FOR_ALL_HINT", player));
        inv.setItem(slot, new SWItem(icon, parse(name, player, shown), Lore.split(lore), false, click -> {
            player.closeInventory();
            openNumber(player, title, allowed, values.getMin(), menu, value -> {
                cannon.getModes().forEach(mode -> callback.accept(mode, value));
                recorder.save();
            });
        }));
    }

    private void priority(SWInventory inv, int slot, Material icon, String name, Player player, CrewRecorder recorder, int current, Runnable menu, IntConsumer callback) {
        described(inv, slot, icon, name, player, current, false, () -> openNumber(player, "CREW_MENU_PRIORITY", ANY_NUMBER, current, menu, priority -> {
            callback.accept(priority);
            recorder.save();
        }));
    }

    private static void described(SWInventory inv, int slot, Material icon, String name, Player player, int current, boolean highlighted, Runnable action) {
        inv.setItem(slot, new SWItem(icon, parse(name, player, current), Lore.split(parse(name + "_HINT", player)), highlighted, click -> {
            player.closeInventory();
            action.run();
        }));
    }

    private static void toggle(SWInventory inv, int slot, Material icon, String name, Player player, boolean current, Consumer<Boolean> callback) {
        inv.setItem(slot, new SWItem(icon, parse(name, player), Lore.split(parse(name + "_HINT", player)), current, click -> callback.accept(!current)));
    }

    /**
     * Opens the settings of a block which is used by the setup or starters.
     */
    void openStarter(Player player, CrewRecorder recorder, RecipeFile file, Position position) {
        if (!file.getUses().contains(position)) return;

        Runnable menu = () -> openStarter(player, recorder, file, position);
        SWInventory inv = new SWInventory(player, 9, parse("CREW_MENU_STARTER", player));
        number(inv, 0, Material.CLOCK, "CREW_MENU_AFTER", player, file.getWait(position), menu, ticks -> {
            file.setWait(position, ticks);
            recorder.save();
        });
        button(inv, 1, Material.REDSTONE_LAMP, "CREW_MENU_UNTIL", player, () -> recorder.repeatStarter(file, position));
        button(inv, 2, Material.REPEATER, "CREW_MENU_STEPS", player, () -> openSteps(player, recorder, file));
        file.getInterval(position).ifPresent(current -> number(inv, 3, Material.CLOCK, "CREW_MENU_INTERVAL", player, current, menu, ticks -> {
            file.setInterval(position, ticks);
            recorder.save();
        }));
        button(inv, 8, Material.LAVA_BUCKET, "CREW_MENU_REMOVE", player, () -> {
            file.removeUse(position);
            recorder.save();
        });
        inv.open();
    }

    /**
     * Opens everything done in the file, to add, change and remove waits.
     */
    private void openSteps(Player player, CrewRecorder recorder, RecipeFile file) {
        Set<Integer> missing = file.getMissingWaits();
        List<SWListInv.SWListEntry<Map.Entry<Integer, String>>> entries = new ArrayList<>();
        for (Map.Entry<Integer, String> step : file.getSteps().entrySet()) {
            boolean wait = isWait(step.getValue());
            List<String> lore = new ArrayList<>();
            if (missing.contains(step.getKey())) lore.add(parse("CREW_MENU_WAIT_MISSING", player));
            lore.add(parse(wait ? "CREW_MENU_WAIT_HINT" : "CREW_MENU_STEP_HINT", player));
            Material icon = missing.contains(step.getKey()) ? Material.RED_DYE : wait ? Material.CLOCK : Material.PAPER;
            entries.add(new SWListInv.SWListEntry<>(new SWItem(icon, "§e" + step.getValue(), Lore.split(lore), false, null), step));
        }
        new SWListInv<>(player, parse("CREW_MENU_STEPS", player), entries, (click, step) -> {
            String line = step.getValue();
            if (isWait(line) && !click.isRightClick()) {
                player.closeInventory();
                openNumber(player, "CREW_MENU_TICKS", NUMBER, RecipeFile.ticks(line.split("\\s+")), () -> openSteps(player, recorder, file), ticks -> {
                    file.replaceStep(step.getKey(), line, RecipeFile.wait(ticks));
                    recorder.save();
                });
                return;
            }
            if (isWait(line)) {
                file.replaceStep(step.getKey(), line);
            } else {
                file.replaceStep(step.getKey(), line, RecipeFile.wait(0), line);
            }
            recorder.save();
            openSteps(player, recorder, file);
        }).open();
    }

    private static boolean isWait(String line) {
        return line.split("\\s+")[0].equals("WAIT");
    }

    void openDelay(Player player, int current, IntConsumer callback) {
        openNumber(player, "CREW_MENU_TICKS", NUMBER, current, () -> {
            // Was not opened from a menu
        }, callback);
    }

    /**
     * @param menu what to open after the input, but not if the player closes it
     */
    private void openNumber(Player player, String title, String allowed, int current, Runnable menu, IntConsumer callback) {
        SWAnvilInv inv = new SWAnvilInv(player, parse(title, player), String.valueOf(current));
        inv.setItem(Material.CLOCK);
        inv.setCallback(text -> {
            String number = text.trim();
            if (number.matches(allowed)) {
                callback.accept(Integer.parseInt(number));
            } else {
                BauSystem.MESSAGE.send("CREW_INVALID_NUMBER", player);
            }
            reopen(player, menu);
        });
        inv.open();
    }

    /**
     * @param menu opens the menu with the item again
     */
    private void number(SWInventory inv, int slot, Material icon, String name, Player player, int current, Runnable menu, IntConsumer callback) {
        inv.setItem(slot, new SWItem(icon, parse(name, player, current), click -> {
            player.closeInventory();
            openNumber(player, "CREW_MENU_TICKS", NUMBER, current, menu, callback);
        }));
    }

    /**
     * The input is only closed after its callback, together with everything opened until then.
     */
    static void reopen(Player player, Runnable menu) {
        BauSystem.runTaskLater(BauSystem.getInstance(), () -> {
            // Somebody else may have closed the recipe or the player left
            if (player.isOnline() && SWPlayer.of(player).hasComponent(CrewRecorder.class)) menu.run();
        }, 1);
    }

    private static void button(SWInventory inv, int slot, Material icon, String name, Player player, Runnable action) {
        inv.setItem(slot, new SWItem(icon, parse(name, player), click -> {
            player.closeInventory();
            action.run();
        }));
    }

    private static String parse(String key, Player player, Object... params) {
        return BauSystem.MESSAGE.parse(key, player, params);
    }
}
