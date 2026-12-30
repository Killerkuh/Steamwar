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

package de.steamwar.bausystem.region.fixed;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.region.*;
import de.steamwar.bausystem.region.flags.ChangedMode;
import de.steamwar.bausystem.region.flags.Flag;
import de.steamwar.bausystem.region.flags.TestblockMode;
import de.steamwar.bausystem.utils.FlatteningWrapper;
import de.steamwar.bausystem.utils.PasteBuilder;
import de.steamwar.bausystem.utils.RegionSnapshot;
import de.steamwar.core.Core;
import de.steamwar.sql.GameModeConfig;
import de.steamwar.sql.SchematicType;
import lombok.NonNull;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import yapion.hierarchy.types.YAPIONObject;

import javax.annotation.Nullable;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.logging.Level;
import java.util.stream.Collectors;

public class FixedRegion implements Region {

    private static final File backupFolder = new File(Bukkit.getWorlds().get(0).getWorldFolder(), "backup");
    private static final DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy.MM.dd' 'HH:mm:ss");
    private static final int MAX_BACKUPS = 20;

    private final String name;
    private final UUID uuid;
    private final FixedRegionData flagStorage;
    private final Prototype prototype;
    private final String skin;

    private final Area area;
    private final Area build;
    private final Area testblock;
    private final int floorLevel;
    private final int waterLevel;
    private final GameModeConfig<Material, String> gameModeConfig;
    private final RegionHistory regionHistory = new RegionHistory.Impl(20) {
        @Override
        public boolean undo() {
            takePendingSnapshot();
            return super.undo();
        }

        @Override
        public boolean redo() {
            takePendingSnapshot();
            return super.redo();
        }
    };

    /**
     * The snapshot of a requested backup until it is taken, only used on the main thread
     */
    @Nullable
    private CompletableFuture<RegionSnapshot> pendingSnapshot = null;

    private final RegionBackups regionBackups = new RegionBackups() {
        private CompletableFuture<Optional<Backup>> latestBackup = CompletableFuture.completedFuture(Optional.empty());

        @Override
        public CompletableFuture<Optional<Backup>> create(BackupType backupType) {
            // The pending snapshot will contain everything up to now as well
            if (pendingSnapshot != null) return latestBackup;

            CompletableFuture<RegionSnapshot> snapshot = new CompletableFuture<>();
            pendingSnapshot = snapshot;
            CompletableFuture<Optional<Backup>> previousBackup = latestBackup;
            latestBackup = snapshot.whenComplete((taken, throwable) -> {
                pendingSnapshot = null;
                // Changes made from now on are not part of this backup. Only saved once the backup is written
                if (taken != null && backupType == BackupType.AUTOMATIC) {
                    flagStorage.getBackedMap().put(Flag.CHANGED, ChangedMode.NO_CHANGE);
                }
            }).thenApplyAsync(this::write, BackupScheduler.WRITER).exceptionally(throwable -> {
                BauSystem.getInstance().getLogger().log(Level.SEVERE, "Could not create a backup of " + name, throwable);
                return Optional.empty();
            }).thenApplyAsync(backup -> {
                if (backupType == BackupType.AUTOMATIC) saveChanged(backup.isPresent());
                return backup;
            }, BackupScheduler.MAIN_THREAD);

            // One after another, repeated calls must not pile up snapshots
            previousBackup.whenComplete((previous, throwable) -> {
                if (!BauSystem.getInstance().isEnabled()) return;
                RegionSnapshot.takeAsync(area.getMinPoint(false), area.getMaxPoint(false), snapshot);
            });
            return latestBackup;
        }

        private void saveChanged(boolean written) {
            if (!written) {
                flagStorage.set(Flag.CHANGED, ChangedMode.HAS_CHANGE);
            } else if (flagStorage.getBackedMap().replace(Flag.CHANGED, ChangedMode.NO_CHANGE, ChangedMode.HAS_CHANGE)) {
                // Nothing changed since the snapshot, set only saves a different value
                flagStorage.set(Flag.CHANGED, ChangedMode.NO_CHANGE);
            }
        }

        private Optional<Backup> write(RegionSnapshot snapshot) {
            final File definedBackupFolder = new File(new File(backupFolder, prototype.getName()), name);
            //noinspection ResultOfMethodCallIgnored
            definedBackupFolder.mkdirs();

            // Outside of definedBackupFolder, an incomplete backup must never be listed
            final File tempFile = new File(backupFolder, uuid + ".tmp");
            final File backupFile = new File(definedBackupFolder, snapshot.getTime().format(formatter) + ".schem");
            try {
                Clipboard clipboard = snapshot.toClipboard(area.getMinPoint(false));
                FlatteningWrapper.impl.saveSchematic(clipboard, tempFile);
                Files.move(tempFile.toPath(), backupFile.toPath(), StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException | WorldEditException e) {
                throw new CompletionException(e);
            } finally {
                // Only still there if the backup failed
                tempFile.delete();
            }

            File[] currentBackups = definedBackupFolder.listFiles();
            if (currentBackups != null && currentBackups.length > MAX_BACKUPS) {
                Arrays.sort(currentBackups, Comparator.comparingLong(File::lastModified));
                for (int i = 0; i < currentBackups.length - MAX_BACKUPS; i++) {
                    currentBackups[i].delete();
                }
            }
            return Optional.of(new BackupImpl(backupFile));
        }

        @Override
        public @NonNull List<Backup> list() {
            final File definedBackupFolder = new File(new File(backupFolder, prototype.getName()), name);
            //noinspection ResultOfMethodCallIgnored
            definedBackupFolder.mkdirs();

            File[] currentBackups = definedBackupFolder.listFiles();
            if (currentBackups == null || currentBackups.length == 0) {
                return Collections.emptyList();
            }
            List<File> files = new ArrayList<>(Arrays.asList(currentBackups));
            files.sort(Comparator.comparingLong(File::lastModified));
            return files.stream().map(BackupImpl::new).collect(Collectors.toList());
        }

        @Nullable
        @Override
        public Backup get(String name) {
            final File definedBackupFolder = new File(new File(backupFolder, prototype.getName()), FixedRegion.this.name);
            //noinspection ResultOfMethodCallIgnored
            definedBackupFolder.mkdirs();
            File[] files = definedBackupFolder.listFiles((dir, s) -> s.equals(name.replace('_', ' ') + ".schem"));
            if (files == null || files.length == 0) return null;
            return new BackupImpl(files[0]);
        }
    };

    /**
     * Has to be called before the region gets replaced, a requested backup must not contain the replacement.
     */
    private void takePendingSnapshot() {
        if (pendingSnapshot != null) {
            pendingSnapshot.complete(new RegionSnapshot(area.getMinPoint(false), area.getMaxPoint(false)));
        }
    }

    private class BackupImpl extends RegionBackups.Backup {

        private final File file;

        public BackupImpl(File file) {
            super(RegionBackups.BackupType.AUTOMATIC, file.getName().replace(' ', '_').replace(".schem", ""), flagStorage);
            this.file = file;
        }

        @Override
        public boolean load() {
            if (!file.exists()) return false;
            takePendingSnapshot();
            EditSession editSession = new PasteBuilder(new PasteBuilder.FileProvider(file))
                    .pastePoint(area.getMinPoint(false).add(prototype.getSizeX() / 2, 0, prototype.getSizeZ() / 2))
                    .minPoint(area.getMinPoint(false))
                    .maxPoint(area.getMaxPoint(false))
                    .waterLevel(waterLevel)
                    .run();
            regionHistory.remember(editSession);
            return true;
        }

        @Override
        public void delete() {
            file.delete();
        }
    }

    public FixedRegion(String name, FixedRegionData flagStorage, Prototype prototype, YAPIONObject regionConfig, YAPIONObject regionData) {
        this.name = name;
        uuid = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
        this.flagStorage = flagStorage;
        this.prototype = prototype;
        this.skin = prototype.getDefaultSkin();

        Point minPoint;
        if (regionConfig.containsKey("minX", Integer.class) && regionConfig.containsKey("minY", Integer.class) && regionConfig.containsKey("minZ", Integer.class)) {
            minPoint = new Point(regionConfig.getInt("minX"), regionConfig.getInt("minY"), regionConfig.getInt("minZ"));
        } else {
            throw new IllegalArgumentException("minX and minY and minZ are required");
        }
        Point maxPoint = minPoint.add(prototype.getSizeX() - 1, prototype.getSizeY() - 1, prototype.getSizeZ() - 1);

        area = new Area() {
            @Override
            public @NonNull Point getMinPoint(boolean extension) {
                return minPoint;
            }

            @Override
            public @NonNull Point getMaxPoint(boolean extension) {
                return maxPoint;
            }

            @Override
            public @NonNull Point getCopyPoint() {
                return minPoint;
            }

            @Nullable
            @Override
            public File getResetFile() {
                return prototype.getSkinMap().get(skin).getSchematicFile();
            }

            @Override
            public void reset(PasteBuilder pasteBuilder, boolean extension) {
                pasteBuilder.reset(extension)
                        .minPoint(getMinPoint(extension))
                        .maxPoint(getMaxPoint(extension))
                        .waterLevel(waterLevel);
                if (pasteBuilder.getClipboardProvider().is(PasteBuilder.SchematicProvider.class)) {
                    SchematicType schematicType = pasteBuilder.getClipboardProvider().as(PasteBuilder.SchematicProvider.class).getSchematic().getSchemtype();
                    pasteBuilder.rotate(schematicType.fightType() || schematicType.check());
                }
                pasteBuilder.pastePoint(minPoint.add(prototype.getSizeX() / 2, 0, prototype.getSizeZ() / 2));
                takePendingSnapshot();
                regionHistory.remember(pasteBuilder.run());
            }
        };

        if (prototype.getBuild() != null) {
            Point minPointBuild = minPoint.add(prototype.getBuild().getOffsetX(), prototype.getBuild().getOffsetY(), prototype.getBuild().getOffsetZ());
            Point maxPointBuild = minPointBuild.add(prototype.getBuild().getSizeX() - 1, prototype.getBuild().getSizeY() - 1, prototype.getBuild().getSizeZ() - 1);

            Point minPointBuildExtension = minPointBuild.subtract(prototype.getBuild().getExtensionNegativeX(), prototype.getBuild().getExtensionNegativeY(), prototype.getBuild().getExtensionNegativeZ());
            Point maxPointBuildExtension = maxPointBuild.add(prototype.getBuild().getExtensionPositiveX(), prototype.getBuild().getExtensionPositiveY(), prototype.getBuild().getExtensionPositiveZ());

            Point copyPoint;
            if (!prototype.getBuild().isHasCopyPoint() && (prototype.getCopyPointOffsetX() != 0 || prototype.getCopyPointOffsetY() != 0 || prototype.getCopyPointOffsetZ() != 0)) {
                copyPoint = minPoint.add(prototype.getCopyPointOffsetX(), prototype.getCopyPointOffsetY(), prototype.getCopyPointOffsetZ());
            } else if (prototype.getBuild().getCopyOffsetX() != 0 || prototype.getBuild().getCopyOffsetY() != 0 || prototype.getBuild().getCopyOffsetZ() != 0) {
                copyPoint = minPointBuild.add(prototype.getBuild().getCopyOffsetX(), prototype.getBuild().getCopyOffsetY(), prototype.getBuild().getCopyOffsetZ());
            } else {
                copyPoint = minPointBuild.add(prototype.getBuild().getSizeX() / 2, 0, prototype.getBuild().getSizeZ());
            }

            build = new Area() {
                @Override
                public @NonNull Point getMinPoint(boolean extension) {
                    return extension ? minPointBuildExtension : minPointBuild;
                }

                @Override
                public @NonNull Point getMaxPoint(boolean extension) {
                    return extension ? maxPointBuildExtension : maxPointBuild;
                }

                @Override
                public @NonNull Point getCopyPoint() {
                    return copyPoint;
                }

                @Nullable
                @Override
                public File getResetFile() {
                    return prototype.getSkinMap().get(skin).getBuildSchematicFile();
                }

                @Override
                public void reset(PasteBuilder pasteBuilder, boolean extension) {
                    pasteBuilder.reset(extension)
                            .minPoint(getMinPoint(extension))
                            .maxPoint(getMaxPoint(extension))
                            .waterLevel(waterLevel);
                    if (pasteBuilder.getClipboardProvider().is(PasteBuilder.SchematicProvider.class)) {
                        SchematicType schematicType = pasteBuilder.getClipboardProvider().as(PasteBuilder.SchematicProvider.class).getSchematic().getSchemtype();
                        pasteBuilder.rotate(schematicType.fightType() || schematicType.check());
                    }
                    pasteBuilder.pastePoint(minPointBuild.add(prototype.getBuild().getSizeX() / 2, 0, prototype.getBuild().getSizeZ() / 2));
                    takePendingSnapshot();
                    regionHistory.remember(pasteBuilder.run());
                }
            };
        } else {
            build = Area.EMPTY;
        }

        if (prototype.getTestblock() != null) {
            Point minPointTestblock = minPoint.add(prototype.getTestblock().getOffsetX(), prototype.getTestblock().getOffsetY(), prototype.getTestblock().getOffsetZ());
            Point maxPointTestblock = minPointTestblock.add(prototype.getTestblock().getSizeX() - 1, prototype.getTestblock().getSizeY() - 1, prototype.getTestblock().getSizeZ() - 1);

            Point minPointTestblockExtension = minPointTestblock.subtract(prototype.getTestblock().getExtensionNegativeX(), prototype.getTestblock().getExtensionNegativeY(), prototype.getTestblock().getExtensionNegativeZ());
            Point maxPointTestblockExtension = maxPointTestblock.add(prototype.getTestblock().getExtensionPositiveX(), prototype.getTestblock().getExtensionPositiveY(), prototype.getTestblock().getExtensionPositiveZ());

            Point copyPoint;
            if (prototype.getTestblock().getCopyOffsetX() != 0 || prototype.getTestblock().getCopyOffsetY() != 0 || prototype.getTestblock().getCopyOffsetZ() != 0) {
                copyPoint = minPointTestblock.add(prototype.getTestblock().getCopyOffsetX(), prototype.getTestblock().getCopyOffsetY(), prototype.getTestblock().getCopyOffsetZ());
            } else {
                copyPoint = minPointTestblock.add(prototype.getTestblock().getSizeX() / 2, 0, -1);
            }

            testblock = new Area() {
                @Override
                public @NonNull Point getMinPoint(boolean extension) {
                    return extension ? minPointTestblockExtension : minPointTestblock;
                }

                @Override
                public @NonNull Point getMaxPoint(boolean extension) {
                    return extension ? maxPointTestblockExtension : maxPointTestblock;
                }

                @Override
                public @NonNull Point getCopyPoint() {
                    return copyPoint;
                }

                @Nullable
                @Override
                public File getResetFile() {
                    return prototype.getSkinMap().get(skin).getTestblockSchematicFile();
                }

                @Override
                public void reset(PasteBuilder pasteBuilder, boolean extension) {
                    pasteBuilder.reset(extension)
                            .minPoint(getMinPoint(extension))
                            .maxPoint(getMaxPoint(extension))
                            .waterLevel(waterLevel);
                    if (pasteBuilder.getClipboardProvider().is(PasteBuilder.SchematicProvider.class)) {
                        SchematicType schematicType = pasteBuilder.getClipboardProvider().as(PasteBuilder.SchematicProvider.class).getSchematic().getSchemtype();
                        pasteBuilder.rotate(schematicType.fightType() || schematicType.check());
                    }
                    Point pastePoint = minPointTestblock.add(prototype.getTestblock().getSizeX() / 2, 0, prototype.getTestblock().getSizeZ() / 2);
                    if (pasteBuilder.getClipboardProvider().is(PasteBuilder.SchematicProvider.class)) {
                        SchematicType schematicType = pasteBuilder.getClipboardProvider().as(PasteBuilder.SchematicProvider.class).getSchematic().getSchemtype();
                        if (schematicType.getKuerzel().equalsIgnoreCase("wg")) {
                            pastePoint = pastePoint.add(0, 0, 1);
                        }
                        if (schematicType.getKuerzel().equalsIgnoreCase("ws")) {
                            pastePoint = pastePoint.add(-1, 0, 1);
                        }
                        if (schematicType.getKuerzel().equalsIgnoreCase("as")) {
                            pastePoint = pastePoint.add(-1, 0, 1);
                        }
                    }
                    pasteBuilder.pastePoint(pastePoint);
                    takePendingSnapshot();
                    regionHistory.remember(pasteBuilder.run());
                }
            };
        } else {
            testblock = Area.EMPTY;
        }

        if (!testblock.isEmpty() && !build.isEmpty()) {
            if (testblock.getMinPoint(false).getZ() > build.getMinPoint(false).getZ()) {
                flagStorage.getBackedMap().put(Flag.TESTBLOCK, TestblockMode.SOUTH);
            } else {
                flagStorage.getBackedMap().put(Flag.TESTBLOCK, TestblockMode.NORTH);
            }
        } else {
            flagStorage.getBackedMap().put(Flag.TESTBLOCK, TestblockMode.NO_VALUE);
        }

        floorLevel = prototype.getFloorOffset() != 0 ? minPoint.getY() + prototype.getFloorOffset() : 0;
        waterLevel = prototype.getWaterOffset() != 0 ? minPoint.getX() + prototype.getWaterOffset() : 0;

        File found = null;
        File baseFile = new File(BauSystem.getInstance().getDataFolder().getParentFile(), "FightSystem");
        for (int version = Core.getVersion(); version >= 15; version--) {
            File specific = new File(baseFile, prototype.getDisplayName() + version + ".yml");
            if (specific.exists()) {
                found = specific;
                break;
            }
        }
        if (found == null) {
            this.gameModeConfig = GameModeConfig.getDefaults();
        } else {
            this.gameModeConfig = GameModeConfig.getByFileName(found);
        }
    }

    @Override
    public @NonNull UUID getID() {
        return uuid;
    }

    @Override
    public @NonNull RegionType getType() {
        return RegionType.NORMAL;
    }

    @Override
    public @NonNull RegionData getRegionData() {
        return flagStorage;
    }

    @Override
    public @NonNull Area getArea() {
        return area;
    }

    @Override
    public @NonNull Area getBuildArea() {
        return build;
    }

    @Override
    public @NonNull Area getTestblockArea() {
        return testblock;
    }

    @Override
    public @NonNull GameModeConfig<Material, String> getGameModeConfig() {
        return gameModeConfig;
    }

    @Override
    public @NonNull RegionHistory getHistory() {
        return regionHistory;
    }

    @Override
    public @NonNull RegionBackups getBackups() {
        return regionBackups;
    }
}
