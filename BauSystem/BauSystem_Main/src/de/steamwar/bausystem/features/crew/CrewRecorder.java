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
import de.steamwar.bausystem.SWUtils;
import de.steamwar.bausystem.features.crew.CrewMarkers.Kind;
import de.steamwar.core.SWPlayer;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Lets a player work on the recipe of a {@link CrewSession} by clicking on the blocks of the schematic. They are not triggered by that.
 */
public class CrewRecorder implements Listener, SWPlayer.Component {

    private static final int STATUS_TICKS = 20;

    @Getter
    private final Player player;
    @Getter
    private final CrewSession session;
    private final CrewMenu menu;
    private final CrewHotbar hotbar;

    private CrewView view;
    private BukkitTask status;
    private boolean visible = true;

    @Getter
    private Stage stage = Stage.SETUP;
    /** The cannon currently worked on, others may work on it as well */
    @Getter
    private Cannon cannon;
    /** The only mode shown of the current cannon, null for all */
    @Getter
    private Mode shownMode;
    /** What to do with the next clicked block instead of everything else, null if there is nothing */
    private Consumer<Position> choice;

    CrewRecorder(Player player, CrewSession session, CrewMenu menu) {
        this.player = player;
        this.session = session;
        this.menu = menu;
        this.hotbar = new CrewHotbar(player);
    }

    @Override
    public void onMount(SWPlayer player) {
        Bukkit.getPluginManager().registerEvents(this, BauSystem.getInstance());
        view = new CrewView(this.player, session::location, this::onMarkerClick);
        session.join(this);
        refresh();
        status = BauSystem.runTaskTimer(BauSystem.getInstance(), this::showStatus, 0, STATUS_TICKS);
    }

    @Override
    public void onUnmount(SWPlayer player) {
        HandlerList.unregisterAll(this);
        status.cancel();
        hotbar.show(false);
        session.leave(this);
        view.close();
    }

    CrewRecipe getRecipe() {
        return session.getRecipe();
    }

    /**
     * Has to be called after every change of the recipe.
     */
    void save() {
        session.save();
    }

    /**
     * @return the shot currently recorded with the cannon or null
     */
    Shot getShot() {
        return cannon == null ? null : cannon.getShot();
    }

    public void setStage(Stage stage) {
        if (isBusy()) {
            message("CREW_FINISH_SHOT");
            return;
        }
        this.stage = stage;
        choice = null;
        message("CREW_STAGE_" + stage.name() + "_HINT");
        refresh();
    }

    public void setVisible(boolean visible) {
        this.visible = visible;
        refresh();
    }

    void refresh() {
        // Somebody else may have removed or loaded it
        if (cannon != null && !getRecipe().getCannons().contains(cannon)) cannon = null;
        if (cannon == null || !cannon.getModes().contains(shownMode)) shownMode = null;
        // Others can begin or finish the shot as well
        if (isBusy()) {
            showTools();
        } else {
            // The player may be placing the TNT which ends the shot right now, that must not go on with the own items
            later(this::showTools);
        }

        CrewMarkers markers = new CrewMarkers();
        if (visible) mark(markers);
        view.show(markers, stage != Stage.OPERATE && !isBusy());
    }

    private void showTools() {
        if (hotbar.show(isBusy())) choice = null;
    }

    /**
     * Shows what the player is working on above the hotbar.
     */
    private void showStatus() {
        String text;
        if (isBusy()) {
            Shot shot = getShot();
            String mode = shot.getEdited() == null || shot.isCopy() ? BauSystem.MESSAGE.parse("CREW_STATUS_NEW", player) : shot.getEdited().getName();
            text = BauSystem.MESSAGE.parse("CREW_STATUS_SHOT", player, cannon.getName(), mode, shot.getTnt().size() + shot.getLast().size(), session.states(cannon).size());
        } else if (cannon != null && session.isFlyingFrom(cannon)) {
            text = BauSystem.MESSAGE.parse("CREW_STATUS_FLYING", player, cannon.getName());
        } else if (stage == Stage.CANNONS && cannon != null) {
            text = BauSystem.MESSAGE.parse("CREW_STATUS_CANNON", player, cannon.getName(), cannon.getModes().size());
        } else {
            text = BauSystem.MESSAGE.parse("CREW_STAGE_" + stage.name(), player);
        }
        SWUtils.sendToActionbar(player, text);
    }

    private void mark(CrewMarkers markers) {
        getRecipe().mark(markers);
        if (cannon == null) {
            getRecipe().getCannons().forEach(other -> other.mark(markers));
            return;
        }

        getRecipe().getCannons().forEach(other -> other.markTrigger(markers));
        if (getShot() == null && shownMode != null) {
            shownMode.mark(markers, cannon.getName());
            return;
        }

        session.states(cannon).forEach((position, state) -> {
            markers.add(Kind.SETTING, position, state);
            if (!state.startsWith(Mode.UNTIL)) return;

            String[] until = state.split(" ");
            markers.add(Kind.REQUIRE, Position.parse(until[1]), until[2]);
        });
        if (getShot() == null) {
            cannon.markTnt(markers);
        } else {
            markers.add(getShot().getGroups());
            getShot().getConditions().forEach((position, state) -> markers.add(Kind.REQUIRE, position, state));
        }
    }

    void message(String key, Object... params) {
        BauSystem.MESSAGE.sendPrefixless(key, player, params);
    }

    /**
     * @return what a click should do instead of using the block, null to use it normally
     */
    private Runnable action(Position position) {
        if (stage == Stage.OPERATE) return null;

        Material type = session.block(position).getType();
        Optional<Cannon> existing = getRecipe().cannon(position);
        if (isBusy()) {
            if (cannon.isClickedAt(position)) return () -> menu.openCannon(player, this);
            return existing.isPresent() && !cannon.getSettings().contains(position) ? () -> message("CREW_FINISH_SHOT") : null;
        }
        if (existing.isPresent()) return () -> open(existing.get());

        Optional<RecipeFile> user = getRecipe().user(position);
        if (user.isPresent()) return () -> menu.openStarter(player, this, user.get(), position);

        boolean isSetting = CrewBlocks.isSetting(type) && !CrewBlocks.isPassage(type);
        if (stage != Stage.CANNONS) {
            RecipeFile file = stage == Stage.SETUP ? getRecipe().getSetup() : getRecipe().getStarters();
            return isSetting || CrewBlocks.isTrigger(type) ? () -> addStarter(file, position) : null;
        }
        if (cannon != null && cannon.getSettings().contains(position)) return () -> message("CREW_NO_MODE");
        if (CrewBlocks.isTrigger(type)) return () -> open(getRecipe().newCannon(position));
        return isSetting ? () -> message("CREW_NO_MODE") : null;
    }

    private void addStarter(RecipeFile file, Position position) {
        String state = CrewBlocks.state(session.block(position));
        // Every click changes the note, bots do not have to care about it
        boolean pressed = state == null || state.startsWith("note=");
        file.addUse(position, pressed ? null : CrewBlocks.next(session.original(position, state)));
        message("CREW_STARTER_ADDED");
        save();
    }

    /**
     * Selects the cannon and opens its menu.
     */
    void open(Cannon clicked) {
        if (clicked != cannon) select(clicked);
        // Refused while a shot is recorded
        if (clicked == cannon) menu.openCannon(player, this);
    }

    /**
     * @param selected the cannon to work on or null
     */
    public void select(Cannon selected) {
        // Others can finish the shot
        if (isBusy() && !session.isShared(cannon)) {
            message("CREW_FINISH_SHOT");
            return;
        }

        cannon = selected;
        shownMode = null;
        if (selected != null) {
            stage = Stage.CANNONS;
            if (!getRecipe().getCannons().contains(selected)) getRecipe().getCannons().add(selected);
        }
        session.refresh();
    }

    private boolean isBusy() {
        return getShot() != null;
    }

    /**
     * Removes the current cannon, also for everybody else.
     */
    void removeCannon() {
        if (isBusy() || !session.endFlight(cannon)) {
            message(isBusy() ? "CREW_FINISH_SHOT" : "CREW_WAIT_FLIGHT");
            return;
        }
        getRecipe().remove(cannon);
        save();
    }

    public void showMode(Mode mode) {
        shownMode = mode;
        refresh();
    }

    /**
     * @param mode to change or null for a new one
     */
    void record(Mode mode) {
        if (cannon != null) session.begin(cannon, mode, false);
    }

    /**
     * Records a new mode which begins with everything of the given one.
     */
    void recordCopy(Mode base) {
        if (cannon != null) session.begin(cannon, base, true);
    }

    void saveShot() {
        if (isBusy()) session.saveShot(cannon);
    }

    /**
     * Lets the player click on the block which has to be like now after clicking the trigger often enough.
     *
     * @param write gets the other block and its state
     * @param interval gets the time to wait after every click
     */
    private void chooseTarget(Position trigger, BiConsumer<Position, String> write, IntConsumer interval) {
        Material type = session.block(trigger).getType();
        if (CrewBlocks.isPlate(type) || (CrewBlocks.property(type) == null && !CrewBlocks.isTrigger(type))) {
            message("CREW_NOT_CLICKABLE");
            return;
        }
        message("CREW_UNTIL");
        choice = target -> {
            choice = null;
            String state = CrewBlocks.requirement(session.block(target));
            write.accept(target, state);
            message("CREW_UNTIL_ADDED", target + " " + state);
            save();
            menu.openDelay(player, RecipeFile.DEFAULT_INTERVAL, ticks -> {
                interval.accept(ticks);
                save();
            });
        };
    }

    /**
     * Has a block of the setup or starters clicked until another block is as wanted.
     */
    void repeatStarter(RecipeFile file, Position trigger) {
        chooseTarget(trigger, (target, state) -> file.repeatUse(trigger, target + " " + state), ticks -> {
            file.setInterval(trigger, ticks);
            CrewMenu.reopen(player, () -> menu.openStarter(player, this, file, trigger));
        });
    }

    private void onChoice(Position position) {
        if (position == null) {
            message("CREW_OUTSIDE");
        } else {
            choice.accept(position);
        }
    }

    /**
     * Uses a tool of the current shot.
     *
     * @param clicked null if it is not a block of the schematic
     * @param target the same, or the space in front of it for sneaking players
     */
    private void use(CrewTool tool, Position clicked, Position target) {
        switch (tool) {
            case SAVE -> saveShot();
            case CANCEL -> cancelShot();
            case WAIT -> clickWait(clicked);
            case ORDER -> clickTnt(clicked);
            case CONDITION -> clickCondition(target);
            case UNTIL -> {
                if (choice != null) {
                    onChoice(target);
                } else if (clicked == null) {
                    message("CREW_OUTSIDE");
                } else {
                    repeatSetting(clicked);
                }
            }
            default -> throw new IllegalArgumentException(tool + " is used like any other item");
        }
    }

    /**
     * Has a block clicked until another one is as wanted, for the current shot only. The state is the one when it is saved.
     */
    private void repeatSetting(Position trigger) {
        Shot shot = getShot();
        chooseTarget(trigger, (target, state) -> setRepeated(shot, trigger, target, RecipeFile.DEFAULT_INTERVAL), ticks -> setInterval(shot, trigger, ticks));
        if (choice == null) return;

        Consumer<Position> chosen = choice;
        choice = target -> {
            if (!target.equals(trigger)) {
                chosen.accept(target);
            } else if (session.repeated(cannon).containsKey(trigger)) {
                choice = null;
                menu.openRepeated(player, this, trigger);
            }
        };
    }

    private void setRepeated(Shot shot, Position trigger, Position target, int ticks) {
        shot.getRepeated().put(trigger, new Cannon.Repeated(target, ticks));
    }

    /**
     * @param ticks to wait after every click
     */
    void setInterval(Shot shot, Position trigger, int ticks) {
        Cannon.Repeated current = shot == getShot() ? session.repeated(cannon).get(trigger) : null;
        if (current == null) return;
        setRepeated(shot, trigger, current.target(), ticks);
        session.refresh();
    }

    private void clickCondition(Position position) {
        if (position == null) {
            message("CREW_OUTSIDE");
            return;
        }
        String state = CrewBlocks.requirement(session.block(position));
        boolean added = getShot().toggleCondition(position, state);
        message(added ? "CREW_ADDED" : "CREW_REMOVED", added ? position + " " + state : position);
        session.refresh();
    }

    /**
     * Adds or changes the wait before the clicked TNT or trigger, or at the current point of the shot.
     */
    private void clickWait(Position position) {
        Shot shot = getShot();
        Cannon.Repeated clicked = session.repeated(cannon).get(position);
        if (clicked != null) {
            menu.openDelay(player, clicked.ticks(), ticks -> setInterval(shot, position, ticks));
        } else if (shot.getLast().containsKey(position)) {
            openDelay(shot, position);
        } else if (shot.getTnt().contains(position) || (shot.isEmpty() && (position == null || !cannon.isTrigger(position)))) {
            boolean added = shot.toggleBeforeTnt(shot.getBeforeTnt() == null ? 0 : shot.getBeforeTnt());
            message(added ? "CREW_WAIT_TNT" : "CREW_WAIT_REMOVED", 0);
            if (added) menu.openDelay(player, 0, shot::setBeforeTnt);
        } else if (cannon.getTrigger() == null) {
            message("CREW_WAIT_AUTO");
        } else {
            menu.openDelay(player, shot.getBeforeTrigger() == null ? 0 : shot.getBeforeTrigger(), ticks -> {
                shot.setBeforeTrigger(ticks);
                message("CREW_WAIT_TRIGGER", ticks);
            });
        }
    }

    /**
     * Lets the player click on the block which means the current cannon from now on, because it has no trigger.
     *
     * @param then what to do afterwards
     */
    void chooseMarker(Runnable then) {
        message("CREW_MARKER");
        choice = position -> {
            // Somebody else may have removed it
            if (cannon == null) {
                choice = null;
                return;
            }
            Material type = session.block(position).getType();
            boolean used = getRecipe().cannon(position).filter(other -> other != cannon).isPresent() || getRecipe().user(position).isPresent()
                    || cannon.getSettings().contains(position) || CrewBlocks.isSetting(type) || CrewBlocks.isTrigger(type);
            if (used) {
                message("CREW_MARKER_USED");
                return;
            }
            choice = null;
            cannon.setMarker(position);
            save();
            then.run();
        };
    }

    /**
     * Continues with the current cannon without a trigger or creates one, which needs a block to click first.
     */
    public void toggleAutomatic() {
        if (cannon == null || cannon.getTrigger() != null) {
            select(getRecipe().newCannon(null));
            // Refused while a shot is recorded
            if (cannon.getTrigger() != null) return;
        }
        if (isBusy()) {
            saveShot();
            return;
        }
        if (stage != Stage.CANNONS) setStage(Stage.CANNONS);
        if (cannon.getMarker() == null) {
            // The click must not go on with the tools
            chooseMarker(() -> later(() -> record(null)));
        } else {
            record(null);
        }
    }

    /**
     * Adds or removes a wait at the current point of the shot.
     */
    void toggleWait(int ticks) {
        Shot shot = getShot();
        if (shot == null) {
            message("CREW_WAIT_NO_SHOT");
            return;
        }
        if (cannon.getTrigger() == null && !shot.isEmpty()) {
            message("CREW_WAIT_AUTO");
            return;
        }
        String place = shot.isEmpty() ? "CREW_WAIT_TNT" : "CREW_WAIT_TRIGGER";
        message(shot.toggleWait(ticks) ? place : "CREW_WAIT_REMOVED", ticks);
    }

    void checkWaits(RecipeFile file) {
        if (!file.getMissingWaits().isEmpty()) message("CREW_WAIT_MISSING");
    }

    void cancelShot() {
        if (isBusy()) session.cancelShot(cannon);
    }

    private void clickTnt(Position position) {
        Shot current = getShot();
        if (current.moveToEnd(position)) {
            message("CREW_LAST");
            session.refresh();
        } else if (current.getLast().containsKey(position)) {
            openDelay(current, position);
        } else {
            message("CREW_NO_TNT");
        }
    }

    /**
     * Opens how long to wait before the TNT which is placed after everything else.
     */
    private void openDelay(Shot shot, Position position) {
        menu.openDelay(player, Math.max(0, shot.getLast().get(position)), ticks -> {
            shot.getLast().replace(position, ticks);
            session.refresh();
        });
    }

    private void onMarkerClick(Position position) {
        if (choice != null) {
            onChoice(position);
            return;
        }
        Runnable action = action(position);
        if (action != null) action.run();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (!player.equals(event.getPlayer()) || event.getAction().isLeftClick()) return;

        Block block = event.getClickedBlock();
        Position position = block == null ? null : session.position(block.getLocation());
        if (event.getAction() == Action.PHYSICAL) {
            if (position != null && stage != Stage.OPERATE && CrewBlocks.isPlate(block.getType())) event.setCancelled(true);
            return;
        }

        CrewTool tool = isBusy() ? hotbar.held() : null;
        boolean special = tool != null && tool.isSpecial();
        if (special || (choice != null && position != null)) {
            event.setCancelled(true);
            if (event.getHand() != EquipmentSlot.HAND) return;

            Position target = block != null && player.isSneaking() ? session.position(block.getRelative(event.getBlockFace()).getLocation()) : position;
            if (!special) {
                onChoice(target);
            } else if (tool == CrewTool.SAVE || tool == CrewTool.CANCEL) {
                // The click must not go on with the own items
                later(() -> use(tool, position, target));
            } else {
                use(tool, position, target);
            }
            return;
        }
        if (position == null) return;

        Runnable action = action(position);
        if (action != null) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND) action.run();
        } else if (isBusy() && (CrewBlocks.isSetting(block.getType()) || cannon.getSettings().contains(position)) && !session.repeated(cannon).containsKey(position)) {
            getShot().touch(position, CrewBlocks.state(block));
            // The state changes after this event
            later(session::refresh);
        }
    }

    private void later(Runnable runnable) {
        BauSystem.runTaskLater(BauSystem.getInstance(), () -> {
            if (player.isOnline() && SWPlayer.of(player).getComponent(CrewRecorder.class).orElse(null) == this) runnable.run();
        }, 1);
    }

    /**
     * Without this, the second click could happen with another tool.
     */
    @EventHandler
    public void onHeld(PlayerItemHeldEvent event) {
        if (player.equals(event.getPlayer()) && isBusy()) choice = null;
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (player.equals(event.getPlayer()) && CrewHotbar.tool(event.getItemDrop().getItemStack()) != null) event.setCancelled(true);
    }

    /**
     * Players leave after that when the server stops, their own items would be lost.
     */
    @EventHandler
    public void onDisable(PluginDisableEvent event) {
        if (event.getPlugin() == BauSystem.getInstance()) hotbar.show(false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!player.equals(event.getPlayer()) || event.getBlock().getType() != Material.TNT) return;

        Position position = session.position(event.getBlock().getLocation());
        if (position == null) return;
        Shot shot = getShot();
        if (shot == null) {
            if (cannon == null ? session.isShotOpen() : !session.isFlyingFrom(cannon)) message("CREW_NO_SHOT");
            return;
        }
        shot.place(position, Bukkit.getCurrentTick());
        shot.getReplaced().put(position, event.getBlockReplacedState());
        session.refresh();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (!player.equals(event.getPlayer())) return;

        event.setCancelled(true);
        choice = null;
        menu.open(player);
    }
}
