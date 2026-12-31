package com.example.dimmobspawners.client.screen;

import com.example.dimmobspawners.blockentity.AbstractDimensionSpawnerBlockEntity;
import com.example.dimmobspawners.menu.SpawnerMenu;
import com.example.dimmobspawners.client.SpawnerPresetManager;
import com.example.dimmobspawners.network.KillSpawnedPayload;
import com.example.dimmobspawners.network.RequestSpawnedMobsPayload;
import com.example.dimmobspawners.network.RequestSpawnerStatsPayload;
import com.example.dimmobspawners.network.SaveSpawnerSettingsPayload;
import com.example.dimmobspawners.spawner.HabitatType;
import com.example.dimmobspawners.spawner.SpawnerCategory;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/**
 * Unified multi-step GUI for Mob Spawner Normal, Custom, and All:
 * 1. ROOT: "Size" and "Mob Filter" buttons + live status readout
 * 2. SIZE: Area selector (1x1..max) + Mob Spawn Delay (default 0, +/- seconds & minutes) + Per Wave + Done
 * 3. HABITAT: Checkboxes for Land, Water, Air + Confirm
 * 4. CHECKLIST: Scrollable tick-mark list with mob icon/picture next to each name + Select All / Clear + Done
 */
public class SpawnerScreen extends AbstractContainerScreen<SpawnerMenu> {
    private enum Step {
        ROOT,
        SIZE,
        HABITAT,
        MODDED_HABITAT,
        CHECKLIST,
        PRESETS,
        COPY_PASTE,
        SPAWN_LIMIT,
        STATS_MENU,
        STATS_TOTAL,
        STATS_SELECTED,
        BEHAVIOR,
        AUTO_KILL,
        ADVANCED,
        KILL_LOOT_MODE,
        AUTO_KILL_COUNT,
        KILL_MENU,
        KILL_SELECTED
    }

    private static final int PANEL_W = 310;
    private static final int PANEL_H = 240;
    private static final int LIST_ROW_H = 18;
    private static final int VISIBLE_ROWS = 6;
    private static final int MAX_SUGGESTIONS = 5;

    private Step currentStep = Step.ROOT;

    // Draft edits committed when clicking Done
    private boolean draftInitialized = false;
    private int draftSize = 10;
    private int draftHabitatMask = HabitatType.ALL_MASK;
    private int draftModdedHabitatMask = HabitatType.ALL_MASK;
    private boolean viewingModdedOnly = false;
    private boolean draftBlacklist = false;
    private int draftDelayTicks = 0; // Default 0 = continuous, no delay
    private int draftMobsPerWave = 2;
    private int draftWarmupTicks = 10; // Default 0.5s (10 ticks) after redstone ON
    private boolean draftSoundEnabled = true;
    private int draftSpawnLimit = 0;           // 0 = Unlimited (infinity)
    private int draftAutoKillTicks = 0;        // 0 = OFF
    private int draftAutoKillCount = 0;        // 0 = OFF (kill all after N spawned)
    private boolean draftAutoKillWithLoot = true;
    private boolean draftMobCanMove = true;
    private boolean draftMobCanAttack = true;
    private int draftSpawnYOffset = 0;
    private int draftHpMode = 0;
    private boolean draftAutoCollectLoot = false;
    private boolean draftNeverDespawn = false;
    private boolean draftFireImmune = false;
    private int draftXpMultiplier = 0;         // 0=1x, 1=2x, 2=5x
    private int draftMobFormMode = 0;          // 0=Normal, 1=Baby, 2=Giant, 3=Mini
    private boolean draftWaveMode = false;
    private String copyPasteStatus = "";
    private EditBox spawnLimitBox;
    private String spawnLimitInput = "";
    private EditBox autoKillCountBox;
    private String autoKillCountInput = "";
    private EditBox killSearchBox;
    private String killSearchQuery = "";
    private final Set<ResourceLocation> statsSelectedMobs = new LinkedHashSet<>();
    private int statsScrollOffset = 0;
    private int statsRefreshTicker = 0;

    private record CopiedConfig(
            int spawnSize, int habitatMask, int moddedHabitatMask, boolean useBlacklist,
            int spawnDelayTicks, int mobsPerWave, int warmupTicks, boolean soundEnabled,
            int spawnLimit, int autoKillTicks, int autoKillCount, boolean autoKillWithLoot,
            boolean mobCanMove, boolean mobCanAttack,
            int spawnYOffset, int hpMode, boolean autoCollectLoot, boolean neverDespawn,
            boolean fireImmune, int xpMultiplier, int mobFormMode, boolean waveMode,
            List<ResourceLocation> selectedMobs
    ) {}
    private static CopiedConfig clipboardConfig = null;
    private String selectedTierFilter = "ALL"; // "ALL" or exact tier label (mod-defined first, fallback Boss/Semi-Boss/Normal)
    private final List<String> availableTiers = new ArrayList<>();
    private final Map<ResourceLocation, String> tierLabelCache = new HashMap<>();
    private boolean tierDropdownOpen = false;
    private EditBox presetNameBox;
    private String presetNameInput = "";
    private List<SpawnerPresetManager.Preset> cachedPresets = new ArrayList<>();
    private int presetScrollOffset = 0;
    private final Set<ResourceLocation> draftSelectedMobs = new LinkedHashSet<>();

    private final List<SpawnerMenu.ClientMobEntry> filteredList = new ArrayList<>();
    private final Map<ResourceLocation, ItemStack> iconCache = new HashMap<>();
    private final Map<ResourceLocation, LivingEntity> previewEntityCache = new HashMap<>();
    private final Set<ResourceLocation> failedPreviewEntities = new HashSet<>();
    private final Map<ResourceLocation, String> tierCache = new HashMap<>();
    private float playerBestAtk = 1.0f;
    private float playerArmorPts = 0.0f;
    private float playerDmgReduction = 0.0f;
    private float playerMaxHp = 20.0f;
    private boolean hasGunInInventory = false;
    private int scrollOffset = 0;
    private EditBox searchBox;
    private String searchQuery = "";
    private final List<Button> checklistRowButtons = new ArrayList<>();
    private final List<Button> killRowButtons = new ArrayList<>();
    private Button killConfirmBtn = null;
    private boolean killWithLoot = true; // Default: Kill With Loot
    private final Set<ResourceLocation> killSelectedMobs = new LinkedHashSet<>();
    private int killScrollOffset = 0;
    private int killRefreshTicker = 0;
    private SpawnerMenu.ClientMobEntry infoPopupMob = null;

    public SpawnerScreen(SpawnerMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = PANEL_W;
        this.imageHeight = PANEL_H;
        this.menu.setOnStateSynced(this::onMenuSynced);
        this.menu.setOnSpawnedMobsSynced(this::onSpawnedMobsSynced);
        this.menu.setOnStatsSynced(this::onStatsSynced);
    }

    private void loadDraftFromMenu() {
        this.draftSize = this.menu.getSpawnSize();
        this.draftHabitatMask = this.menu.getHabitatMask();
        this.draftBlacklist = this.menu.isUseBlacklist();
        this.draftDelayTicks = this.menu.getSpawnDelayTicks();
        this.draftMobsPerWave = this.menu.getMobsPerWave();
        this.draftWarmupTicks = this.menu.getWarmupConfigTicks();
        this.draftSoundEnabled = this.menu.isSoundEnabled();
        this.draftSpawnLimit = this.menu.getSpawnLimit();
        this.draftAutoKillCount = this.menu.getAutoKillCount();
        this.draftAutoKillTicks = this.menu.getAutoKillTicks();
        this.draftAutoKillWithLoot = this.menu.isAutoKillWithLoot();
        this.draftMobCanMove = this.menu.isMobCanMove();
        this.draftMobCanAttack = this.menu.isMobCanAttack();
        this.draftSpawnYOffset = this.menu.getSpawnYOffset();
        this.draftHpMode = this.menu.getHpMode();
        this.draftAutoCollectLoot = this.menu.isAutoCollectLoot();
        this.draftNeverDespawn = this.menu.isNeverDespawn();
        this.draftFireImmune = this.menu.isFireImmune();
        this.draftXpMultiplier = this.menu.getXpMultiplier();
        this.draftMobFormMode = this.menu.getMobFormMode();
        this.draftWaveMode = this.menu.isWaveMode();
        this.draftSelectedMobs.clear();
        this.draftSelectedMobs.addAll(this.menu.getSelectedMobs());
        this.draftInitialized = true;
    }

    private void onMenuSynced() {
        if (!this.draftInitialized || this.currentStep == Step.ROOT) {
            loadDraftFromMenu();
        }
        rebuildFilteredList();
        refreshWidgets();
    }

    private void onStatsSynced() {
        int maxS = Math.max(0, menu.getSpawnerStats().size() - VISIBLE_ROWS);
        statsScrollOffset = Mth.clamp(statsScrollOffset, 0, maxS);
        if (currentStep == Step.STATS_TOTAL || currentStep == Step.STATS_SELECTED) {
            refreshWidgets();
        }
    }

    private void onSpawnedMobsSynced() {
        Set<ResourceLocation> aliveSet = new HashSet<>();
        for (SpawnerMenu.SpawnedMobEntry e : menu.getAliveSpawnedMobs()) {
            aliveSet.add(e.id());
        }
        // Automatically prune mobs that died or despawned so selection always stays live
        killSelectedMobs.retainAll(aliveSet);
        int maxKillScroll = Math.max(0, menu.getAliveSpawnedMobs().size() - VISIBLE_ROWS);
        killScrollOffset = Mth.clamp(killScrollOffset, 0, maxKillScroll);
        if (currentStep == Step.KILL_SELECTED) {
            rebuildKillRowsOnly();
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (currentStep == Step.KILL_SELECTED) {
            killRefreshTicker++;
            if (killRefreshTicker >= 20) {
                killRefreshTicker = 0;
                PacketDistributor.sendToServer(new RequestSpawnedMobsPayload(menu.getBlockPos()));
            }
        } else {
            killRefreshTicker = 0;
        }
        if (currentStep == Step.STATS_TOTAL || currentStep == Step.STATS_SELECTED) {
            statsRefreshTicker++;
            if (statsRefreshTicker >= 20) {
                statsRefreshTicker = 0;
                PacketDistributor.sendToServer(new RequestSpawnerStatsPayload(menu.getBlockPos()));
            }
        } else {
            statsRefreshTicker = 0;
        }
    }

    @Override
    protected void init() {
        super.init();
        recomputeGearPower();
        if (!this.draftInitialized) {
            loadDraftFromMenu();
        }
        rebuildFilteredList();
        buildCurrentStepWidgets();
    }

    private void refreshWidgets() {
        checklistRowButtons.clear();
        killRowButtons.clear();
        killConfirmBtn = null;
        clearWidgets();
        buildCurrentStepWidgets();
    }

    private void switchStep(Step next) {
        this.currentStep = next;
        this.scrollOffset = 0;
        if (next != Step.CHECKLIST) {
            this.searchQuery = "";
            this.searchBox = null;
            this.checklistRowButtons.clear();
            this.infoPopupMob = null;
            this.tierDropdownOpen = false;
        } else {
            rebuildFilteredList();
        }
        if (next == Step.PRESETS) {
            this.cachedPresets = SpawnerPresetManager.loadAll();
            this.presetScrollOffset = 0;
        } else {
            this.presetNameBox = null;
        }
        if (next == Step.KILL_SELECTED) {
            this.killScrollOffset = 0;
            this.killRefreshTicker = 0;
            PacketDistributor.sendToServer(new RequestSpawnedMobsPayload(menu.getBlockPos()));
        } else {
            this.killSearchBox = null;
        }
        if (next == Step.SPAWN_LIMIT) {
            this.spawnLimitInput = draftSpawnLimit > 0 ? String.valueOf(draftSpawnLimit) : "";
        } else {
            this.spawnLimitBox = null;
        }
        if (next == Step.AUTO_KILL_COUNT) {
            this.autoKillCountInput = draftAutoKillCount > 0 ? String.valueOf(draftAutoKillCount) : "";
        } else {
            this.autoKillCountBox = null;
        }
        if (next == Step.COPY_PASTE) {
            this.copyPasteStatus = "";
        }
        if (next == Step.STATS_TOTAL || next == Step.STATS_SELECTED) {
            this.statsScrollOffset = 0;
            this.statsRefreshTicker = 0;
            PacketDistributor.sendToServer(new RequestSpawnerStatsPayload(menu.getBlockPos()));
        }
        refreshWidgets();
    }


    private boolean matchesSearch(ResourceLocation id, String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return true;
        }
        String q = rawQuery.trim().toLowerCase(Locale.ROOT);
        String fullId = id.toString().toLowerCase(Locale.ROOT);
        if (fullId.contains(q)) {
            return true;
        }
        String displayName = BuiltInRegistries.ENTITY_TYPE.getOptional(id)
                .map(t -> t.getDescription().getString().toLowerCase(Locale.ROOT))
                .orElse("");
        return displayName.contains(q);
    }


    private int searchRank(ResourceLocation id, String q) {
        String displayName = BuiltInRegistries.ENTITY_TYPE.getOptional(id)
                .map(t -> t.getDescription().getString().toLowerCase(Locale.ROOT))
                .orElse("");
        String path = id.getPath().toLowerCase(Locale.ROOT);
        if (displayName.startsWith(q) || path.startsWith(q)) return 0;
        if (displayName.contains(" " + q) || path.contains("_" + q)) return 1;
        if (id.getNamespace().toLowerCase(Locale.ROOT).startsWith(q)) return 2;
        return 3;
    }

    private void rebuildChecklistRowsOnly() {
        for (Button btn : checklistRowButtons) {
            this.removeWidget(btn);
        }
        checklistRowButtons.clear();

        int x = leftPos;
        int y = topPos;
        int listTop = y + 74;

        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int idx = scrollOffset + row;
            if (idx >= filteredList.size()) break;
            SpawnerMenu.ClientMobEntry entry = filteredList.get(idx);
            boolean checked = draftSelectedMobs.contains(entry.id());
            String name = formatMobName(entry.id());
            boolean isModdedMob = !"minecraft".equals(entry.id().getNamespace());
            boolean showTier = isModdedMob && (menu.getCategory() == SpawnerCategory.CUSTOM
                    || (menu.getCategory() == SpawnerCategory.ALL && viewingModdedOnly));
            String tierTag = showTier ? getMobTierTag(entry.id(), checked) : "";
            String label = checked
                    ? "§a✓ " + name + tierTag
                    : "§c✗ §7" + name + tierTag;

            Button rowBtn = Button.builder(Component.literal(label), b -> {
                if (!draftSelectedMobs.remove(entry.id())) {
                    draftSelectedMobs.add(entry.id());
                }
                rebuildChecklistRowsOnly();
            }).bounds(x + 34, listTop + row * LIST_ROW_H, 196, LIST_ROW_H - 1).build();

            Button infoBtn = Button.builder(Component.literal("§bi"), b -> {
                if (infoPopupMob != null && infoPopupMob.id().equals(entry.id())) {
                    infoPopupMob = null;
                } else {
                    infoPopupMob = entry;
                }
            }).bounds(x + 232, listTop + row * LIST_ROW_H, 16, LIST_ROW_H - 1).build();

            checklistRowButtons.add(rowBtn);
            checklistRowButtons.add(infoBtn);
            addRenderableWidget(rowBtn);
            addRenderableWidget(infoBtn);
        }
    }

    private boolean isModdedChecklist() {
        SpawnerCategory cat = menu.getCategory();
        return cat == SpawnerCategory.CUSTOM || (cat == SpawnerCategory.ALL && viewingModdedOnly);
    }

    private String resolveTierLabel(ResourceLocation id) {
        return tierLabelCache.computeIfAbsent(id, mobId -> {
            // 1. FIRST: Show the mob's own mod-defined tier tag if it has one
            String modTier = null;
            Optional<EntityType<?>> optType = BuiltInRegistries.ENTITY_TYPE.getOptional(mobId);
            if (optType.isPresent()) {
                var holder = BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(optType.get());
                for (TagKey<EntityType<?>> tag : holder.tags().toList()) {
                    String tagPath = tag.location().getPath().toLowerCase(Locale.ROOT);
                    if (tagPath.contains("danger_high") || tagPath.contains("extreme")
                            || tagPath.contains("mythic") || tagPath.contains("legendary")) {
                        if (modTier == null) modTier = formatTagLabel(tagPath);
                    } else if (tagPath.contains("danger_med") || tagPath.contains("medium")
                            || tagPath.contains("epic") || tagPath.contains("rare")) {
                        if (modTier == null) modTier = formatTagLabel(tagPath);
                    } else if (tagPath.contains("danger_low") || tagPath.contains("common")
                            || tagPath.contains("easy")) {
                        if (modTier == null) modTier = formatTagLabel(tagPath);
                    } else if (tagPath.contains("miniboss") || tagPath.contains("mini_boss") || tagPath.contains("semi_boss")) {
                        modTier = "Semi-Boss";
                    } else if (tagPath.contains("boss")) {
                        modTier = "Boss";
                    } else if (tagPath.startsWith("tier_") || tagPath.startsWith("tier")) {
                        modTier = formatTagLabel(tagPath);
                    }
                }
            }
            if (modTier != null) {
                return modTier;
            }

            // 2. FALLBACK: If the mod did NOT define a tier, decide Boss / Semi-Boss / Normal from live HP/ATK + name
            float mobHp = 20.0f;
            float mobAtk = 2.0f;
            LivingEntity preview = getPreviewEntity(mobId);
            if (preview != null) {
                try {
                    mobHp = Math.max(1.0f, preview.getMaxHealth());
                    var atkInst = preview.getAttribute(Attributes.ATTACK_DAMAGE);
                    if (atkInst != null) mobAtk = (float) Math.max(0.0, atkInst.getValue());
                } catch (Throwable ignored) {}
            }

            String path = mobId.getPath().toLowerCase(Locale.ROOT);
            if (mobHp >= 200.0f || mobAtk >= 20.0f
                    || path.contains("boss") || path.contains("leviathan") || path.contains("ignis")
                    || path.contains("harbinger") || path.contains("maledictus") || path.contains("monstrosity")
                    || path.contains("remnant") || path.contains("hydra") || path.contains("lich")
                    || path.contains("naga") || path.contains("ur_ghast") || path.contains("snow_queen")
                    || path.contains("wroughtnaut") || path.contains("frostmaw") || path.contains("dragon")
                    || path.contains("wither") || path.contains("warden") || path.contains("elder_guardian")) {
                return "Boss";
            }
            if (mobHp >= 75.0f || mobAtk >= 10.0f
                    || path.contains("miniboss") || path.contains("mini_boss") || path.contains("semi_boss")
                    || path.contains("titan") || path.contains("colossus") || path.contains("overlord")
                    || path.contains("warlord") || path.contains("warchief") || path.contains("champion")
                    || path.contains("alpha") || path.contains("matriarch") || path.contains("patriarch")
                    || path.contains("brute") || path.contains("ravager") || path.contains("golem")
                    || path.contains("giant") || path.contains("king") || path.contains("queen")) {
                return "Semi-Boss";
            }
            return "Normal";
        });
    }

    private void rebuildAvailableTiers() {
        availableTiers.clear();
        if (!isModdedChecklist()) {
            selectedTierFilter = "ALL";
            return;
        }
        int activeMask = viewingModdedOnly ? draftModdedHabitatMask : draftHabitatMask;
        Set<String> found = new LinkedHashSet<>();
        for (SpawnerMenu.ClientMobEntry entry : menu.getAvailableMobs()) {
            if ("minecraft".equals(entry.id().getNamespace())) continue;
            if (!entry.habitat().isSelected(activeMask)) continue;
            found.add(resolveTierLabel(entry.id()));
        }
        List<String> sorted = new ArrayList<>(found);
        sorted.sort((a, b) -> {
            // Put standard priority order first if present, then alphabetical for custom mod tiers
            int pa = a.equals("Boss") ? 0 : a.equals("Semi-Boss") ? 1 : a.equals("Normal") ? 2 : 3;
            int pb = b.equals("Boss") ? 0 : b.equals("Semi-Boss") ? 1 : b.equals("Normal") ? 2 : 3;
            if (pa != pb) return Integer.compare(pa, pb);
            return a.compareToIgnoreCase(b);
        });
        availableTiers.add("ALL");
        availableTiers.addAll(sorted);
        if (!availableTiers.contains(selectedTierFilter)) {
            selectedTierFilter = "ALL";
        }
    }

    private void rebuildKillRowsOnly() {
        for (Button btn : killRowButtons) {
            this.removeWidget(btn);
        }
        killRowButtons.clear();
        if (killConfirmBtn != null) {
            this.removeWidget(killConfirmBtn);
            killConfirmBtn = null;
        }

        int x = leftPos;
        int y = topPos;
        int listTop = y + 72;
        List<SpawnerMenu.SpawnedMobEntry> aliveList = getFilteredAliveMobs();
        int maxS = Math.max(0, aliveList.size() - VISIBLE_ROWS);
        killScrollOffset = Mth.clamp(killScrollOffset, 0, maxS);

        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int idx = killScrollOffset + row;
            if (idx >= aliveList.size()) break;
            SpawnerMenu.SpawnedMobEntry entry = aliveList.get(idx);
            boolean checked = killSelectedMobs.contains(entry.id());
            String name = formatMobName(entry.id());
            String label = checked
                    ? "§a✓ " + name + " §7(×" + entry.count() + ")"
                    : "§c✗ §7" + name + " §7(×" + entry.count() + ")";

            Button rowBtn = Button.builder(Component.literal(label), b -> {
                if (!killSelectedMobs.remove(entry.id())) {
                    killSelectedMobs.add(entry.id());
                }
                rebuildKillRowsOnly();
            }).bounds(x + 34, listTop + row * LIST_ROW_H, 214, LIST_ROW_H - 1).build();
            killRowButtons.add(rowBtn);
            addRenderableWidget(rowBtn);
        }

        int selCount = killSelectedMobs.size();
        killConfirmBtn = Button.builder(
                Component.literal(selCount > 0 ? "§cKill Selected (" + selCount + ")" : "§7Kill Selected (0)"),
                b -> {
                    if (!killSelectedMobs.isEmpty()) {
                        PacketDistributor.sendToServer(new KillSpawnedPayload(
                                menu.getBlockPos(),
                                false,
                                killWithLoot,
                                new ArrayList<>(killSelectedMobs)
                        ));
                        killSelectedMobs.clear();
                        killRefreshTicker = 0;
                        PacketDistributor.sendToServer(new RequestSpawnedMobsPayload(menu.getBlockPos()));
                        rebuildKillRowsOnly();
                    }
                }
        ).bounds(x + 150, y + 204, 130, 22).build();
        killConfirmBtn.active = selCount > 0;
        addRenderableWidget(killConfirmBtn);
    }

    private void rebuildFilteredList() {
        filteredList.clear();
        SpawnerCategory cat = menu.getCategory();
        int activeMask = viewingModdedOnly ? draftModdedHabitatMask : draftHabitatMask;
        rebuildAvailableTiers();

        for (SpawnerMenu.ClientMobEntry entry : menu.getAvailableMobs()) {
            boolean isVanilla = "minecraft".equals(entry.id().getNamespace());

            if (cat == SpawnerCategory.ALL) {
                // In Mob Spawner All: Modded Mob branch shows ONLY modded mobs; main branch shows ONLY vanilla mobs
                if (viewingModdedOnly && isVanilla) continue;
                if (!viewingModdedOnly && !isVanilla) continue;
            } else if (cat == SpawnerCategory.CUSTOM) {
                // In Mob Spawner Custom: ALWAYS show ONLY modded mobs
                if (isVanilla) continue;
            } else {
                // In Mob Spawner Normal: ALWAYS show ONLY vanilla mobs
                if (!isVanilla) continue;
            }

            if (!entry.habitat().isSelected(activeMask)) {
                continue;
            }
            if (!matchesSearch(entry.id(), searchQuery)) {
                continue;
            }
            if (isModdedChecklist() && !"ALL".equals(selectedTierFilter)) {
                String tier = resolveTierLabel(entry.id());
                if (!tier.equalsIgnoreCase(selectedTierFilter)) continue;
            }
            filteredList.add(entry);
        }
        if (searchQuery != null && !searchQuery.isBlank()) {
            String q = searchQuery.trim().toLowerCase(Locale.ROOT);
            filteredList.sort(Comparator.comparingInt(e -> searchRank(e.id(), q)));
        }
        int maxScroll = Math.max(0, filteredList.size() - VISIBLE_ROWS);
        scrollOffset = Mth.clamp(scrollOffset, 0, maxScroll);
    }

    private void adjustDelay(int deltaTicks) {
        // Always allow going down to 0s even if an older config file exists
        draftDelayTicks = Mth.clamp(draftDelayTicks + deltaTicks, 0, AbstractDimensionSpawnerBlockEntity.MAX_DELAY_TICKS);
        refreshWidgets();
    }

    private List<SpawnerMenu.SpawnedMobEntry> getFilteredAliveMobs() {
        List<SpawnerMenu.SpawnedMobEntry> raw = menu.getAliveSpawnedMobs();
        if (killSearchQuery == null || killSearchQuery.isBlank()) {
            return raw;
        }
        List<SpawnerMenu.SpawnedMobEntry> out = new ArrayList<>();
        for (SpawnerMenu.SpawnedMobEntry e : raw) {
            if (matchesSearch(e.id(), killSearchQuery)) {
                out.add(e);
            }
        }
        return out;
    }

    private void adjustAutoKill(int deltaTicks) {
        draftAutoKillTicks = Mth.clamp(draftAutoKillTicks + deltaTicks, 0, AbstractDimensionSpawnerBlockEntity.MAX_DELAY_TICKS);
        refreshWidgets();
    }

    private String formatAutoKill(int ticks) {
        if (ticks <= 0) return "OFF";
        int totalSec = ticks / 20;
        int mins = totalSec / 60;
        int secs = totalSec % 60;
        if (mins > 0 && secs > 0) return mins + "m " + secs + "s";
        if (mins > 0) return mins + "m";
        return secs + "s";
    }

    private void adjustWarmup(int deltaTicks) {
        draftWarmupTicks = Mth.clamp(draftWarmupTicks + deltaTicks, 0, AbstractDimensionSpawnerBlockEntity.MAX_DELAY_TICKS);
        refreshWidgets();
    }

    private String formatWarmup(int ticks) {
        if (ticks <= 0) return "0.0s (Instant)";
        float seconds = ticks / 20.0f;
        if (seconds >= 60.0f) {
            int mins = (int) (seconds / 60);
            float rem = seconds - (mins * 60);
            return rem > 0.05f ? String.format("%dm %.1fs", mins, rem) : mins + "m";
        }
        return String.format("%.1fs", seconds);
    }

    private String formatDelay(int ticks) {
        int totalSeconds = ticks / 20;
        if (totalSeconds <= 0) return "0s (No Delay)";
        int mins = totalSeconds / 60;
        int secs = totalSeconds % 60;
        if (mins > 0 && secs > 0) return mins + "m " + secs + "s";
        if (mins > 0) return mins + "m";
        return secs + "s";
    }

    private void buildCurrentStepWidgets() {
        int x = leftPos;
        int y = topPos;

        switch (currentStep) {
            case ROOT -> {
                // Row 1: Size | Mob Filter
                addRenderableWidget(Button.builder(
                        Component.literal("Size (" + draftSize + "x" + draftSize + ")"),
                        b -> switchStep(Step.SIZE)
                ).bounds(x + 17, y + 72, 134, 18).build());

                addRenderableWidget(Button.builder(
                        Component.literal("Mob Filter"),
                        b -> switchStep(Step.HABITAT)
                ).bounds(x + 159, y + 72, 134, 18).build());

                // Row 2: Kill Spawned Mobs | Spawn Limit
                addRenderableWidget(Button.builder(
                        Component.literal("§cKill Spawned Mobs"),
                        b -> switchStep(Step.KILL_LOOT_MODE)
                ).bounds(x + 17, y + 93, 134, 18).build());

                String limTxt = draftSpawnLimit > 0 ? "§eLimit: " + draftSpawnLimit : "§bLimit: ∞";
                addRenderableWidget(Button.builder(
                        Component.literal(limTxt),
                        b -> switchStep(Step.SPAWN_LIMIT)
                ).bounds(x + 159, y + 93, 134, 18).build());

                // Row 3: Spawner Stats | Mob Behavior
                addRenderableWidget(Button.builder(
                        Component.literal("§aSpawner Stats"),
                        b -> switchStep(Step.STATS_MENU)
                ).bounds(x + 17, y + 114, 134, 18).build());

                addRenderableWidget(Button.builder(
                        Component.literal("§dMob Behavior"),
                        b -> switchStep(Step.BEHAVIOR)
                ).bounds(x + 159, y + 114, 134, 18).build());

                // Row 4: Copy / Paste | Auto-Kill Timer
                addRenderableWidget(Button.builder(
                        Component.literal("§fCopy / Paste"),
                        b -> switchStep(Step.COPY_PASTE)
                ).bounds(x + 17, y + 135, 134, 18).build());

                String akTxt = draftAutoKillTicks > 0 ? "§6Auto-Kill: " + formatAutoKill(draftAutoKillTicks) : "§7Auto-Kill: OFF";
                addRenderableWidget(Button.builder(
                        Component.literal(akTxt),
                        b -> switchStep(Step.AUTO_KILL)
                ).bounds(x + 159, y + 135, 134, 18).build());

                // Row 5: Presets | Sound & FX
                addRenderableWidget(Button.builder(
                        Component.literal("§b★ Presets"),
                        b -> switchStep(Step.PRESETS)
                ).bounds(x + 17, y + 156, 134, 18).build());

                addRenderableWidget(Button.builder(
                        Component.literal(draftSoundEnabled ? "§aSound & FX: ON" : "§cSound & FX: OFF"),
                        b -> {
                            draftSoundEnabled = !draftSoundEnabled;
                            refreshWidgets();
                        }
                ).bounds(x + 159, y + 156, 134, 18).build());

                // Row 6: Advanced (Y-Offset, HP Mode, Auto-Collect, Never Despawn)
                addRenderableWidget(Button.builder(
                        Component.literal("§e⚙ Advanced (Y-Offset / HP / Loot / Despawn)"),
                        b -> switchStep(Step.ADVANCED)
                ).bounds(x + 17, y + 177, 276, 18).build());

                addRenderableWidget(Button.builder(
                        Component.literal("Done"),
                        b -> sendSaveAndClose()
                ).bounds(x + 105, y + 204, 100, 22).build());
            }

            case COPY_PASTE -> {
                addRenderableWidget(Button.builder(
                        Component.literal("§aCopy Current Settings"),
                        b -> {
                            clipboardConfig = new CopiedConfig(
                                    draftSize, draftHabitatMask, draftModdedHabitatMask, draftBlacklist,
                                    draftDelayTicks, draftMobsPerWave, draftWarmupTicks, draftSoundEnabled,
                                    draftSpawnLimit, draftAutoKillTicks, draftAutoKillCount, draftAutoKillWithLoot,
                                    draftMobCanMove, draftMobCanAttack, draftSpawnYOffset, draftHpMode, draftAutoCollectLoot, draftNeverDespawn, draftFireImmune, draftXpMultiplier, draftMobFormMode, draftWaveMode, new ArrayList<>(draftSelectedMobs)
                            );
                            copyPasteStatus = "§aCopied! Open another spawner & click Paste.";
                            refreshWidgets();
                        }
                ).bounds(x + 55, y + 84, 200, 24).build());

                Button pasteBtn = Button.builder(
                        Component.literal(clipboardConfig != null ? "§ePaste Settings" : "§7Paste Settings (Empty)"),
                        b -> {
                            if (clipboardConfig != null) {
                                draftSize = clipboardConfig.spawnSize();
                                draftHabitatMask = clipboardConfig.habitatMask();
                                draftModdedHabitatMask = clipboardConfig.moddedHabitatMask();
                                draftBlacklist = clipboardConfig.useBlacklist();
                                draftDelayTicks = clipboardConfig.spawnDelayTicks();
                                draftMobsPerWave = clipboardConfig.mobsPerWave();
                                draftWarmupTicks = clipboardConfig.warmupTicks();
                                draftSoundEnabled = clipboardConfig.soundEnabled();
                                draftSpawnLimit = clipboardConfig.spawnLimit();
                                draftAutoKillCount = clipboardConfig.autoKillCount();
                                draftAutoKillTicks = clipboardConfig.autoKillTicks();
                                draftAutoKillWithLoot = clipboardConfig.autoKillWithLoot();
                                draftMobCanMove = clipboardConfig.mobCanMove();
                                draftMobCanAttack = clipboardConfig.mobCanAttack();
                                draftSpawnYOffset = clipboardConfig.spawnYOffset();
                                draftHpMode = clipboardConfig.hpMode();
                                draftAutoCollectLoot = clipboardConfig.autoCollectLoot();
                                draftNeverDespawn = clipboardConfig.neverDespawn();
                                draftFireImmune = clipboardConfig.fireImmune();
                                draftXpMultiplier = clipboardConfig.xpMultiplier();
                                draftMobFormMode = clipboardConfig.mobFormMode();
                                draftWaveMode = clipboardConfig.waveMode();
                                draftSelectedMobs.clear();
                                draftSelectedMobs.addAll(clipboardConfig.selectedMobs());
                                copyPasteStatus = "§aPasted! Click Done to save.";
                                refreshWidgets();
                            }
                        }
                ).bounds(x + 55, y + 118, 200, 24).build();
                pasteBtn.active = (clipboardConfig != null);
                addRenderableWidget(pasteBtn);

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(Step.ROOT))
                        .bounds(x + 30, y + 204, 80, 22).build());
                addRenderableWidget(Button.builder(Component.literal("Done"), b -> sendSaveAndClose())
                        .bounds(x + 200, y + 204, 80, 22).build());
            }

            case SPAWN_LIMIT -> {
                spawnLimitBox = new EditBox(font, x + 85, y + 82, 140, 20, Component.literal("Spawn Limit"));
                spawnLimitBox.setHint(Component.literal("§7Enter number..."));
                spawnLimitBox.setMaxLength(9);
                spawnLimitBox.setFilter(s -> s.isEmpty() || s.matches("\\d+"));
                spawnLimitBox.setValue(spawnLimitInput);
                spawnLimitBox.setResponder(v -> spawnLimitInput = v);
                addRenderableWidget(spawnLimitBox);

                addRenderableWidget(Button.builder(Component.literal("§aSubmit"), b -> {
                    String raw = spawnLimitInput == null ? "" : spawnLimitInput.trim();
                    if (raw.isEmpty()) {
                        draftSpawnLimit = 0;
                    } else {
                        try {
                            int parsed = Integer.parseInt(raw);
                            draftSpawnLimit = Math.max(0, parsed);
                        } catch (NumberFormatException ignored) {
                            draftSpawnLimit = 0;
                        }
                    }
                    spawnLimitInput = draftSpawnLimit > 0 ? String.valueOf(draftSpawnLimit) : "";
                    refreshWidgets();
                }).bounds(x + 85, y + 110, 140, 22).build());

                addRenderableWidget(Button.builder(Component.literal("§bReset (Unlimited ∞)"), b -> {
                    draftSpawnLimit = 0;
                    spawnLimitInput = "";
                    refreshWidgets();
                }).bounds(x + 85, y + 138, 140, 22).build());

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(Step.ROOT))
                        .bounds(x + 30, y + 204, 80, 22).build());
                addRenderableWidget(Button.builder(Component.literal("Done"), b -> sendSaveAndClose())
                        .bounds(x + 200, y + 204, 80, 22).build());
            }

            case STATS_MENU -> {
                addRenderableWidget(Button.builder(
                        Component.literal("§aTotal Mob"),
                        b -> switchStep(Step.STATS_TOTAL)
                ).bounds(x + 65, y + 88, 180, 26).build());

                addRenderableWidget(Button.builder(
                        Component.literal("§eSelected Mob"),
                        b -> {
                            statsSelectedMobs.clear();
                            switchStep(Step.STATS_SELECTED);
                        }
                ).bounds(x + 65, y + 124, 180, 26).build());

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(Step.ROOT))
                        .bounds(x + 115, y + 194, 80, 22).build());
            }

            case STATS_TOTAL -> {
                addRenderableWidget(Button.builder(Component.literal("§bRefresh"), b -> {
                    PacketDistributor.sendToServer(new RequestSpawnerStatsPayload(menu.getBlockPos()));
                }).bounds(x + 115, y + 158, 80, 20).build());

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(Step.STATS_MENU))
                        .bounds(x + 115, y + 200, 80, 22).build());
            }

            case STATS_SELECTED -> {
                List<SpawnerMenu.MobStatEntry> stats = menu.getSpawnerStats();
                int listTop = y + 66;
                int rows = 5;
                for (int r = 0; r < rows; r++) {
                    int idx = statsScrollOffset + r;
                    if (idx >= stats.size()) break;
                    SpawnerMenu.MobStatEntry entry = stats.get(idx);
                    boolean checked = statsSelectedMobs.contains(entry.id());
                    String name = formatMobName(entry.id());
                    String lbl = (checked ? "§a✓ " : "§c✗ §7") + name + " §7(A:" + entry.alive() + " D:" + entry.dead() + " T:" + entry.total() + ")";
                    addRenderableWidget(Button.builder(Component.literal(lbl), b -> {
                        if (!statsSelectedMobs.remove(entry.id())) {
                            statsSelectedMobs.add(entry.id());
                        }
                        refreshWidgets();
                    }).bounds(x + 14, listTop + r * 19, 256, 17).build());
                }

                addRenderableWidget(Button.builder(Component.literal("^"), b -> {
                    statsScrollOffset = Math.max(0, statsScrollOffset - 1);
                    refreshWidgets();
                }).bounds(x + 276, listTop, 18, 22).build());

                addRenderableWidget(Button.builder(Component.literal("v"), b -> {
                    int maxS = Math.max(0, stats.size() - rows);
                    statsScrollOffset = Math.min(maxS, statsScrollOffset + 1);
                    refreshWidgets();
                }).bounds(x + 276, listTop + rows * 19 - 22, 18, 22).build());

                addRenderableWidget(Button.builder(Component.literal("§bRefresh"), b -> {
                    PacketDistributor.sendToServer(new RequestSpawnerStatsPayload(menu.getBlockPos()));
                }).bounds(x + 115, y + 204, 80, 22).build());

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(Step.STATS_MENU))
                        .bounds(x + 20, y + 204, 80, 22).build());
            }

            case BEHAVIOR -> {
                addRenderableWidget(Button.builder(
                        Component.literal(draftMobCanMove ? "§a✓ Can Move: ON" : "§c✗ Can Move: OFF"),
                        b -> {
                            draftMobCanMove = !draftMobCanMove;
                            refreshWidgets();
                        }
                ).bounds(x + 55, y + 76, 200, 24).build());

                addRenderableWidget(Button.builder(
                        Component.literal(draftMobCanAttack ? "§a✓ Can Attack: ON" : "§c✗ Can Attack: OFF"),
                        b -> {
                            draftMobCanAttack = !draftMobCanAttack;
                            refreshWidgets();
                        }
                ).bounds(x + 55, y + 116, 200, 24).build());

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(Step.ROOT))
                        .bounds(x + 30, y + 204, 80, 22).build());
                addRenderableWidget(Button.builder(Component.literal("Done"), b -> sendSaveAndClose())
                        .bounds(x + 200, y + 204, 80, 22).build());
            }

            case AUTO_KILL -> {
                addRenderableWidget(Button.builder(Component.literal("-5m"), b -> adjustAutoKill(-6000))
                        .bounds(x + 18, y + 88, 38, 18).build());
                addRenderableWidget(Button.builder(Component.literal("-1m"), b -> adjustAutoKill(-1200))
                        .bounds(x + 60, y + 88, 38, 18).build());
                addRenderableWidget(Button.builder(Component.literal("-10s"), b -> adjustAutoKill(-200))
                        .bounds(x + 102, y + 88, 42, 18).build());
                addRenderableWidget(Button.builder(Component.literal("+10s"), b -> adjustAutoKill(200))
                        .bounds(x + 166, y + 88, 42, 18).build());
                addRenderableWidget(Button.builder(Component.literal("+1m"), b -> adjustAutoKill(1200))
                        .bounds(x + 212, y + 88, 38, 18).build());
                addRenderableWidget(Button.builder(Component.literal("+5m"), b -> adjustAutoKill(6000))
                        .bounds(x + 254, y + 88, 38, 18).build());

                addRenderableWidget(Button.builder(Component.literal("§7Reset (OFF)"), b -> {
                    draftAutoKillTicks = 0;
                    refreshWidgets();
                }).bounds(x + 105, y + 116, 100, 18).build());

                addRenderableWidget(Button.builder(
                        Component.literal(draftAutoKillWithLoot ? "§a✓ Drop Loot: ON" : "§c✗ Drop Loot: OFF"),
                        b -> {
                            draftAutoKillWithLoot = !draftAutoKillWithLoot;
                            refreshWidgets();
                        }
                ).bounds(x + 75, y + 148, 160, 22).build());

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(Step.ROOT))
                        .bounds(x + 30, y + 204, 80, 22).build());
                addRenderableWidget(Button.builder(Component.literal("Done"), b -> sendSaveAndClose())
                        .bounds(x + 200, y + 204, 80, 22).build());
            }

            case ADVANCED -> {
                // Row 1: Y-Offset (- / +) centered
                addRenderableWidget(Button.builder(Component.literal("-"), b -> {
                    draftSpawnYOffset = Math.max(-5, draftSpawnYOffset - 1);
                    refreshWidgets();
                }).bounds(x + 60, y + 52, 28, 18).build());

                addRenderableWidget(Button.builder(Component.literal("+"), b -> {
                    draftSpawnYOffset = Math.min(10, draftSpawnYOffset + 1);
                    refreshWidgets();
                }).bounds(x + 222, y + 52, 28, 18).build());

                // Row 2: HP Mode | Mob Form (Normal/Baby/Giant/Mini)
                String hpTxt = switch (draftHpMode) {
                    case 1 -> "§cHP: 1-HP Farm";
                    case 2 -> "§eHP: 2x HP";
                    case 3 -> "§6HP: 5x HP";
                    default -> "§aHP: Normal";
                };
                addRenderableWidget(Button.builder(Component.literal(hpTxt), b -> {
                    draftHpMode = (draftHpMode + 1) % 4;
                    refreshWidgets();
                }).bounds(x + 17, y + 80, 134, 20).build());

                String formTxt = switch (draftMobFormMode) {
                    case 1 -> "§bForm: Baby";
                    case 2 -> "§dForm: Giant";
                    case 3 -> "§eForm: Mini";
                    default -> "§aForm: Normal";
                };
                addRenderableWidget(Button.builder(Component.literal(formTxt), b -> {
                    draftMobFormMode = (draftMobFormMode + 1) % 4;
                    refreshWidgets();
                }).bounds(x + 159, y + 80, 134, 20).build());

                // Row 3: Auto-Collect Loot | XP Multiplier
                addRenderableWidget(Button.builder(
                        Component.literal(draftAutoCollectLoot ? "§a✓ Auto-Collect: ON" : "§c✗ Auto-Collect: OFF"),
                        b -> {
                            draftAutoCollectLoot = !draftAutoCollectLoot;
                            refreshWidgets();
                        }
                ).bounds(x + 17, y + 106, 134, 20).build());

                String xpTxt = switch (draftXpMultiplier) {
                    case 1 -> "§aXP: 2x Tank";
                    case 2 -> "§6XP: 5x Tank";
                    default -> "§fXP: 1x Tank";
                };
                addRenderableWidget(Button.builder(Component.literal(xpTxt), b -> {
                    draftXpMultiplier = (draftXpMultiplier + 1) % 3;
                    refreshWidgets();
                }).bounds(x + 159, y + 106, 134, 20).build());

                // Row 4: Never Despawn | Fire/Sunburn Immune
                addRenderableWidget(Button.builder(
                        Component.literal(draftNeverDespawn ? "§a✓ Never Despawn" : "§7✗ Never Despawn"),
                        b -> {
                            draftNeverDespawn = !draftNeverDespawn;
                            refreshWidgets();
                        }
                ).bounds(x + 17, y + 132, 134, 20).build());

                addRenderableWidget(Button.builder(
                        Component.literal(draftFireImmune ? "§a✓ Fire/Sun Immune" : "§7✗ Fire/Sun Immune"),
                        b -> {
                            draftFireImmune = !draftFireImmune;
                            refreshWidgets();
                        }
                ).bounds(x + 159, y + 132, 134, 20).build());

                // Row 5: Arena Wave Mode (full width)
                addRenderableWidget(Button.builder(
                        Component.literal(draftWaveMode ? "§d✓ Arena Wave Mode: ON (Wait for Clear)" : "§7✗ Arena Wave Mode: OFF"),
                        b -> {
                            draftWaveMode = !draftWaveMode;
                            refreshWidgets();
                        }
                ).bounds(x + 17, y + 158, 276, 20).build());

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(Step.ROOT))
                        .bounds(x + 30, y + 204, 80, 22).build());
                addRenderableWidget(Button.builder(Component.literal("Done"), b -> sendSaveAndClose())
                        .bounds(x + 200, y + 204, 80, 22).build());
            }

            case KILL_LOOT_MODE -> {
                addRenderableWidget(Button.builder(
                        Component.literal(killWithLoot ? "§a✓ Kill With Loot (Default)" : "§7Kill With Loot"),
                        b -> {
                            killWithLoot = true;
                            draftAutoKillWithLoot = true;
                            switchStep(Step.KILL_MENU);
                        }
                ).bounds(x + 65, y + 76, 180, 26).build());

                addRenderableWidget(Button.builder(
                        Component.literal(!killWithLoot ? "§c✓ Kill Without Loot" : "§7Kill Without Loot"),
                        b -> {
                            killWithLoot = false;
                            draftAutoKillWithLoot = false;
                            switchStep(Step.KILL_MENU);
                        }
                ).bounds(x + 65, y + 108, 180, 26).build());

                String countLabel = draftAutoKillCount > 0
                        ? "§eKill at Count: " + draftAutoKillCount
                        : "§7Kill at Count: OFF";
                addRenderableWidget(Button.builder(
                        Component.literal(countLabel),
                        b -> switchStep(Step.AUTO_KILL_COUNT)
                ).bounds(x + 65, y + 140, 180, 26).build());

                addRenderableWidget(Button.builder(
                        Component.literal("Back"),
                        b -> switchStep(Step.ROOT)
                ).bounds(x + 115, y + 194, 80, 22).build());
            }

            case AUTO_KILL_COUNT -> {
                autoKillCountBox = new EditBox(font, x + 85, y + 82, 140, 20, Component.literal("Kill at Count"));
                autoKillCountBox.setHint(Component.literal("§7Enter number (e.g. 50)"));
                autoKillCountBox.setMaxLength(9);
                autoKillCountBox.setFilter(s -> s.isEmpty() || s.matches("\\d+"));
                autoKillCountBox.setValue(autoKillCountInput);
                autoKillCountBox.setResponder(v -> autoKillCountInput = v);
                addRenderableWidget(autoKillCountBox);

                addRenderableWidget(Button.builder(Component.literal("§aSubmit"), b -> {
                    String raw = autoKillCountInput == null ? "" : autoKillCountInput.trim();
                    if (raw.isEmpty()) {
                        draftAutoKillCount = 0;
                    } else {
                        try {
                            int parsed = Integer.parseInt(raw);
                            draftAutoKillCount = Math.max(0, parsed);
                        } catch (NumberFormatException ignored) {
                            draftAutoKillCount = 0;
                        }
                    }
                    autoKillCountInput = draftAutoKillCount > 0 ? String.valueOf(draftAutoKillCount) : "";
                    refreshWidgets();
                }).bounds(x + 85, y + 110, 140, 22).build());

                addRenderableWidget(Button.builder(Component.literal("§cReset (OFF)"), b -> {
                    draftAutoKillCount = 0;
                    autoKillCountInput = "";
                    refreshWidgets();
                }).bounds(x + 85, y + 138, 140, 22).build());

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(Step.KILL_LOOT_MODE))
                        .bounds(x + 30, y + 204, 80, 22).build());
                addRenderableWidget(Button.builder(Component.literal("Done"), b -> sendSaveAndClose())
                        .bounds(x + 200, y + 204, 80, 22).build());
            }

            case KILL_MENU -> {
                addRenderableWidget(Button.builder(
                        Component.literal("§cKill All Spawned Mobs"),
                        b -> {
                            PacketDistributor.sendToServer(new KillSpawnedPayload(menu.getBlockPos(), true, killWithLoot, List.of()));
                            switchStep(Step.ROOT);
                        }
                ).bounds(x + 65, y + 88, 180, 26).build());

                addRenderableWidget(Button.builder(
                        Component.literal("§eKill Selected Mobs"),
                        b -> {
                            killSelectedMobs.clear();
                            switchStep(Step.KILL_SELECTED);
                        }
                ).bounds(x + 65, y + 124, 180, 26).build());

                addRenderableWidget(Button.builder(
                        Component.literal("Back"),
                        b -> switchStep(Step.KILL_LOOT_MODE)
                ).bounds(x + 115, y + 194, 80, 22).build());
            }

            case KILL_SELECTED -> {

                // Quick toolbar: Select All / Clear / Refresh
                addRenderableWidget(Button.builder(Component.literal("All"), b -> {
                    for (SpawnerMenu.SpawnedMobEntry e : getFilteredAliveMobs()) {
                        killSelectedMobs.add(e.id());
                    }
                    rebuildKillRowsOnly();
                }).bounds(x + 14, y + 32, 56, 17).build());

                addRenderableWidget(Button.builder(Component.literal("Clear"), b -> {
                    killSelectedMobs.clear();
                    rebuildKillRowsOnly();
                }).bounds(x + 74, y + 32, 60, 17).build());

                addRenderableWidget(Button.builder(Component.literal("§bRefresh"), b -> {
                    PacketDistributor.sendToServer(new RequestSpawnedMobsPayload(menu.getBlockPos()));
                }).bounds(x + 138, y + 32, 68, 17).build());

                // Search Bar inside Kill Selected Mobs
                killSearchBox = new EditBox(font, x + 14, y + 52, 240, 16, Component.literal("Search Kill"));
                killSearchBox.setHint(Component.literal("§7Search spawned mob name or mod ID..."));
                killSearchBox.setMaxLength(64);
                killSearchBox.setValue(killSearchQuery);
                killSearchBox.setResponder(v -> {
                    killSearchQuery = v;
                    killScrollOffset = 0;
                    rebuildKillRowsOnly();
                });
                addRenderableWidget(killSearchBox);

                addRenderableWidget(Button.builder(Component.literal("×"), b -> {
                    killSearchQuery = "";
                    if (killSearchBox != null) {
                        killSearchBox.setValue("");
                    }
                    killScrollOffset = 0;
                    rebuildKillRowsOnly();
                }).bounds(x + 258, y + 52, 18, 16).build());

                int listTop = y + 72;
                rebuildKillRowsOnly();

                // Scroll buttons
                addRenderableWidget(Button.builder(Component.literal("^"), b -> {
                    killScrollOffset = Math.max(0, killScrollOffset - 1);
                    rebuildKillRowsOnly();
                }).bounds(x + 276, listTop, 18, 22).build());

                addRenderableWidget(Button.builder(Component.literal("v"), b -> {
                    int maxS = Math.max(0, getFilteredAliveMobs().size() - VISIBLE_ROWS);
                    killScrollOffset = Math.min(maxS, killScrollOffset + 1);
                    rebuildKillRowsOnly();
                }).bounds(x + 276, listTop + VISIBLE_ROWS * LIST_ROW_H - 22, 18, 22).build());

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(Step.KILL_MENU))
                        .bounds(x + 30, y + 204, 80, 22).build());
            }


            case PRESETS -> {
                presetNameBox = new EditBox(font, x + 14, y + 40, 194, 18, Component.literal("Preset Name"));
                presetNameBox.setHint(Component.literal("§7Type preset name (unlimited)..."));
                presetNameBox.setMaxLength(40);
                presetNameBox.setValue(presetNameInput);
                presetNameBox.setResponder(v -> presetNameInput = v);
                addRenderableWidget(presetNameBox);

                addRenderableWidget(Button.builder(Component.literal("§aSave New"), b -> {
                    String name = presetNameInput == null ? "" : presetNameInput.trim();
                    if (name.isEmpty()) {
                        name = "Preset " + (cachedPresets.size() + 1);
                    }
                    List<String> ids = new ArrayList<>();
                    for (ResourceLocation id : draftSelectedMobs) ids.add(id.toString());
                    SpawnerPresetManager.addOrReplace(new SpawnerPresetManager.Preset(
                            name, draftSize, draftHabitatMask, draftModdedHabitatMask,
                            draftBlacklist, draftDelayTicks, draftMobsPerWave,
                            draftWarmupTicks, draftSoundEnabled, ids
                    ));
                    presetNameInput = "";
                    cachedPresets = SpawnerPresetManager.loadAll();
                    refreshWidgets();
                }).bounds(x + 214, y + 40, 82, 18).build());

                int pTop = y + 66;
                int pRows = 6;
                for (int row = 0; row < pRows; row++) {
                    int idx = presetScrollOffset + row;
                    if (idx >= cachedPresets.size()) break;
                    SpawnerPresetManager.Preset preset = cachedPresets.get(idx);
                    int ry = pTop + row * 21;

                    addRenderableWidget(Button.builder(
                            Component.literal("§eLoad: §f" + preset.name() + " §7(" + preset.selectedMobIds().size() + ")"),
                            b -> {
                                draftSize = preset.spawnSize();
                                draftHabitatMask = preset.habitatMask();
                                draftModdedHabitatMask = preset.moddedHabitatMask();
                                draftBlacklist = preset.useBlacklist();
                                draftDelayTicks = preset.spawnDelayTicks();
                                draftMobsPerWave = preset.mobsPerWave();
                                draftWarmupTicks = preset.warmupTicks();
                                draftSoundEnabled = preset.soundEnabled();
                                draftSelectedMobs.clear();
                                for (String s : preset.selectedMobIds()) {
                                    ResourceLocation rl = ResourceLocation.tryParse(s);
                                    if (rl != null) draftSelectedMobs.add(rl);
                                }
                                switchStep(Step.ROOT);
                            }
                    ).bounds(x + 14, ry, 212, 18).build());

                    addRenderableWidget(Button.builder(Component.literal("§cDel"), b -> {
                        SpawnerPresetManager.deleteByName(preset.name());
                        cachedPresets = SpawnerPresetManager.loadAll();
                        presetScrollOffset = Math.max(0, Math.min(presetScrollOffset, Math.max(0, cachedPresets.size() - pRows)));
                        refreshWidgets();
                    }).bounds(x + 230, ry, 40, 18).build());
                }

                addRenderableWidget(Button.builder(Component.literal("^"), b -> {
                    presetScrollOffset = Math.max(0, presetScrollOffset - 1);
                    refreshWidgets();
                }).bounds(x + 276, pTop, 18, 22).build());

                addRenderableWidget(Button.builder(Component.literal("v"), b -> {
                    int maxS = Math.max(0, cachedPresets.size() - pRows);
                    presetScrollOffset = Math.min(maxS, presetScrollOffset + 1);
                    refreshWidgets();
                }).bounds(x + 276, pTop + pRows * 21 - 22, 18, 22).build());

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(Step.ROOT))
                        .bounds(x + 30, y + 206, 80, 22).build());
                addRenderableWidget(Button.builder(Component.literal("Done"), b -> sendSaveAndClose())
                        .bounds(x + 200, y + 206, 80, 22).build());
            }

            case SIZE -> {
                int maxSize = Math.max(1, menu.getMaxSizeConfig());
                // Area size controls
                addRenderableWidget(Button.builder(Component.literal("-"), b -> {
                    draftSize = Math.max(1, draftSize - 1);
                    refreshWidgets();
                }).bounds(x + 60, y + 54, 28, 18).build());

                addRenderableWidget(Button.builder(Component.literal("+"), b -> {
                    draftSize = Math.min(maxSize, draftSize + 1);
                    refreshWidgets();
                }).bounds(x + 202, y + 54, 28, 18).build());

                // Redstone Start Delay (Warmup): default 0.5s (10t), adjustable with -5s/-0.5s/+0.5s/+5s
                addRenderableWidget(Button.builder(Component.literal("-5s"), b -> adjustWarmup(-100))
                        .bounds(x + 14, y + 92, 34, 18).build());
                addRenderableWidget(Button.builder(Component.literal("-0.5s"), b -> adjustWarmup(-10))
                        .bounds(x + 52, y + 92, 40, 18).build());
                addRenderableWidget(Button.builder(Component.literal("+0.5s"), b -> adjustWarmup(10))
                        .bounds(x + 198, y + 92, 40, 18).build());
                addRenderableWidget(Button.builder(Component.literal("+5s"), b -> adjustWarmup(100))
                        .bounds(x + 242, y + 92, 34, 18).build());

                // Mob Spawn Delay controls: -1m, -1s, +1s, +1m (Default: 0s)
                addRenderableWidget(Button.builder(Component.literal("-1m"), b -> adjustDelay(-1200))
                        .bounds(x + 14, y + 132, 34, 18).build());
                addRenderableWidget(Button.builder(Component.literal("-1s"), b -> adjustDelay(-20))
                        .bounds(x + 52, y + 132, 34, 18).build());
                addRenderableWidget(Button.builder(Component.literal("+1s"), b -> adjustDelay(20))
                        .bounds(x + 204, y + 132, 34, 18).build());
                addRenderableWidget(Button.builder(Component.literal("+1m"), b -> adjustDelay(1200))
                        .bounds(x + 242, y + 132, 34, 18).build());

                // Mobs per wave controls
                addRenderableWidget(Button.builder(Component.literal("-"), b -> {
                    draftMobsPerWave = Math.max(1, draftMobsPerWave - 1);
                    refreshWidgets();
                }).bounds(x + 60, y + 170, 28, 18).build());

                addRenderableWidget(Button.builder(Component.literal("+"), b -> {
                    draftMobsPerWave = Math.min(menu.getMaxPerWaveConfig(), draftMobsPerWave + 1);
                    refreshWidgets();
                }).bounds(x + 202, y + 170, 28, 18).build());

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(Step.ROOT))
                        .bounds(x + 30, y + 204, 80, 22).build());
                addRenderableWidget(Button.builder(Component.literal("Done"), b -> sendSaveAndClose())
                        .bounds(x + 200, y + 204, 80, 22).build());
            }

            case HABITAT -> {
                for (int i = 0; i < HabitatType.values().length; i++) {
                    HabitatType h = HabitatType.values()[i];
                    boolean checked = h.isSelected(draftHabitatMask);
                    String label = checked
                            ? "§a✓ " + h.getDisplayName() + " (ON)"
                            : "§c✗ §7" + h.getDisplayName() + " (OFF)";
                    addRenderableWidget(Button.builder(Component.literal(label), b -> {
                        draftHabitatMask = h.toggle(draftHabitatMask);
                        rebuildFilteredList();
                        refreshWidgets();
                    }).bounds(x + 75, y + 58 + i * 26, 160, 22).build());
                }

                // Mob Spawner All: add dedicated "Modded Mob" button to pick Land/Water/Air modded mobs separately
                if (menu.getCategory() == SpawnerCategory.ALL) {
                    addRenderableWidget(Button.builder(
                            Component.literal("§d★ Modded Mob ▶"),
                            b -> {
                                viewingModdedOnly = true;
                                switchStep(Step.MODDED_HABITAT);
                            }
                    ).bounds(x + 75, y + 140, 160, 22).build());
                }

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(Step.ROOT))
                        .bounds(x + 30, y + 180, 80, 22).build());
                addRenderableWidget(Button.builder(Component.literal("Confirm"), b -> {
                    viewingModdedOnly = (menu.getCategory() == SpawnerCategory.CUSTOM);
                    switchStep(Step.CHECKLIST);
                }).bounds(x + 200, y + 180, 80, 22).build());
            }

            case MODDED_HABITAT -> {
                for (int i = 0; i < HabitatType.values().length; i++) {
                    HabitatType h = HabitatType.values()[i];
                    boolean checked = h.isSelected(draftModdedHabitatMask);
                    String label = checked
                            ? "§a✓ " + h.getDisplayName() + " (ON)"
                            : "§c✗ §7" + h.getDisplayName() + " (OFF)";
                    addRenderableWidget(Button.builder(Component.literal(label), b -> {
                        draftModdedHabitatMask = h.toggle(draftModdedHabitatMask);
                        rebuildFilteredList();
                        refreshWidgets();
                    }).bounds(x + 75, y + 68 + i * 28, 160, 22).build());
                }

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> {
                    viewingModdedOnly = false;
                    switchStep(Step.HABITAT);
                }).bounds(x + 30, y + 180, 80, 22).build());
                addRenderableWidget(Button.builder(Component.literal("Confirm"), b -> {
                    viewingModdedOnly = true;
                    switchStep(Step.CHECKLIST);
                }).bounds(x + 200, y + 180, 80, 22).build());
            }

            case CHECKLIST -> {
                checklistRowButtons.clear();
                // Quick toolbar: Select All / Clear / Mode toggle
                addRenderableWidget(Button.builder(Component.literal("All"), b -> {
                    for (SpawnerMenu.ClientMobEntry e : filteredList) {
                        draftSelectedMobs.add(e.id());
                    }
                    rebuildChecklistRowsOnly();
                }).bounds(x + 14, y + 32, 48, 17).build());

                addRenderableWidget(Button.builder(Component.literal("Clear"), b -> {
                    for (SpawnerMenu.ClientMobEntry e : filteredList) {
                        draftSelectedMobs.remove(e.id());
                    }
                    rebuildChecklistRowsOnly();
                }).bounds(x + 66, y + 32, 52, 17).build());

                addRenderableWidget(Button.builder(
                        Component.literal(draftBlacklist ? "Blacklist" : "Whitelist"),
                        b -> {
                            draftBlacklist = !draftBlacklist;
                            refreshWidgets();
                        }
                ).bounds(x + 122, y + 32, 74, 17).build());

                boolean moddedCtx = isModdedChecklist();
                int searchW = moddedCtx ? 168 : 240;

                // Live Search Bar (searches display name, mod ID/namespace, and entity ID!)
                searchBox = new EditBox(font, x + 14, y + 53, searchW, 16, Component.literal("Search"));
                searchBox.setHint(Component.literal("§7Search mob name or mod ID..."));
                searchBox.setMaxLength(64);
                searchBox.setValue(searchQuery);
                searchBox.setResponder(val -> {
                    searchQuery = val;
                    scrollOffset = 0;
                    tierDropdownOpen = false;
                    rebuildFilteredList();
                    rebuildChecklistRowsOnly();
                });
                addRenderableWidget(searchBox);

                // Clear search button
                addRenderableWidget(Button.builder(Component.literal("×"), b -> {
                    searchQuery = "";
                    if (searchBox != null) {
                        searchBox.setValue("");
                    }
                    scrollOffset = 0;
                    rebuildFilteredList();
                    rebuildChecklistRowsOnly();
                }).bounds(x + 14 + searchW + 2, y + 53, 16, 16).build());

                // Dynamic Tier Filter button RIGHT BESIDE the Search Bar (Custom & All->Modded only)
                if (moddedCtx) {
                    String tfLabel;
                    if ("ALL".equals(selectedTierFilter)) {
                        tfLabel = "§fTier: All ▾";
                    } else {
                        String shortT = selectedTierFilter.length() > 8
                                ? selectedTierFilter.substring(0, 7) + "."
                                : selectedTierFilter;
                        String col = selectedTierFilter.equals("Boss") ? "§c"
                                : selectedTierFilter.equals("Semi-Boss") ? "§e"
                                : selectedTierFilter.equals("Normal") ? "§a" : "§d";
                        tfLabel = col + shortT + " ▾";
                    }
                    addRenderableWidget(Button.builder(Component.literal(tfLabel), b -> {
                        tierDropdownOpen = !tierDropdownOpen;
                        infoPopupMob = null;
                    }).bounds(x + 202, y + 53, 74, 16).build());
                }

                int listTop = y + 74;
                rebuildChecklistRowsOnly();

                // Scroll buttons
                addRenderableWidget(Button.builder(Component.literal("^"), b -> {
                    scrollOffset = Math.max(0, scrollOffset - 1);
                    rebuildChecklistRowsOnly();
                }).bounds(x + 276, listTop, 18, 22).build());

                addRenderableWidget(Button.builder(Component.literal("v"), b -> {
                    int maxScroll = Math.max(0, filteredList.size() - VISIBLE_ROWS);
                    scrollOffset = Math.min(maxScroll, scrollOffset + 1);
                    rebuildChecklistRowsOnly();
                }).bounds(x + 276, listTop + VISIBLE_ROWS * LIST_ROW_H - 22, 18, 22).build());

                addRenderableWidget(Button.builder(Component.literal("Back"), b -> switchStep(
                        (menu.getCategory() == SpawnerCategory.ALL && viewingModdedOnly) ? Step.MODDED_HABITAT : Step.HABITAT))
                        .bounds(x + 30, y + 206, 80, 22).build());
                addRenderableWidget(Button.builder(Component.literal("Done"), b -> sendSaveAndClose())
                        .bounds(x + 200, y + 206, 80, 22).build());
            }
        }
    }

    private ItemStack getMobIcon(ResourceLocation mobId) {
        return iconCache.computeIfAbsent(mobId, id -> {
            Optional<EntityType<?>> opt = BuiltInRegistries.ENTITY_TYPE.getOptional(id);
            if (opt.isPresent()) {
                SpawnEggItem egg = SpawnEggItem.byId(opt.get());
                if (egg != null) {
                    return new ItemStack(egg);
                }
            }
            return ItemStack.EMPTY;
        });
    }


    private LivingEntity getPreviewEntity(ResourceLocation mobId) {
        if (failedPreviewEntities.contains(mobId)) {
            return null;
        }
        if (previewEntityCache.containsKey(mobId)) {
            return previewEntityCache.get(mobId);
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return null;
        }
        try {
            Optional<EntityType<?>> opt = BuiltInRegistries.ENTITY_TYPE.getOptional(mobId);
            if (opt.isPresent()) {
                Entity created = opt.get().create(mc.level);
                if (created instanceof LivingEntity living) {
                    previewEntityCache.put(mobId, living);
                    return living;
                }
            }
            previewEntityCache.put(mobId, null);
        } catch (Throwable ignored) {
            failedPreviewEntities.add(mobId);
        }
        return null;
    }


    /**
     * Analyzes the player's CURRENT live inventory, equipped armor, and offhand EVERY time
     * the spawner block GUI is opened, computing attacking damage & tanking survivability.
     */
    private void recomputeGearPower() {
        tierCache.clear();
        tierLabelCache.clear();
        Minecraft mc = Minecraft.getInstance();
        float bestAtk = 1.0f; // Bare hand fallback
        float armorPts = 0.0f;
        float toughness = 0.0f;
        float maxHp = 20.0f;
        boolean foundGun = false;

        if (mc.player != null) {
            maxHp = Math.max(1.0f, mc.player.getMaxHealth());
            armorPts = mc.player.getArmorValue();
            try {
                var toughInst = mc.player.getAttribute(Attributes.ARMOR_TOUGHNESS);
                if (toughInst != null) toughness = (float) Math.max(0.0, toughInst.getValue());
            } catch (Throwable ignored) {}

            // Collect all inventory stacks (main inventory + hotbar + offhand + armor)
            List<ItemStack> allStacks = new ArrayList<>();
            allStacks.addAll(mc.player.getInventory().items);
            allStacks.addAll(mc.player.getInventory().offhand);
            allStacks.addAll(mc.player.getInventory().armor);

            float bestBagArmor = 0.0f;
            for (ItemStack stack : allStacks) {
                if (stack.isEmpty()) continue;
                Item item = stack.getItem();
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
                String path = id != null ? id.getPath().toLowerCase(Locale.ROOT) : "";
                String ns = id != null ? id.getNamespace().toLowerCase(Locale.ROOT) : "";

                // Read real attack damage modifier (works for vanilla & modded swords/axes/weapons!)
                try {
                    ItemAttributeModifiers mods = stack.getAttributeModifiers();
                    float itemAtk = 1.0f;
                    for (var entry : mods.modifiers()) {
                        if (entry.attribute().is(Attributes.ATTACK_DAMAGE)
                                && (entry.slot() == EquipmentSlotGroup.MAINHAND || entry.slot() == EquipmentSlotGroup.ANY)) {
                            itemAtk += (float) entry.modifier().amount();
                        }
                    }
                    if (itemAtk > bestAtk) {
                        bestAtk = itemAtk;
                    }
                } catch (Throwable ignored) {}

                // Detect ranged / gun weapons in inventory
                boolean isGun = path.contains("gun") || path.contains("rifle") || path.contains("pistol")
                        || path.contains("shotgun") || path.contains("sniper") || path.contains("smg")
                        || path.contains("launcher") || path.contains("cannon") || path.contains("blaster")
                        || path.contains("laser") || path.contains("plasma") || path.contains("rpg")
                        || ns.contains("tacz") || ns.contains("timeless") || ns.contains("pointblank");
                if (isGun) {
                    foundGun = true;
                    float gunEst = (path.contains("rpg") || path.contains("launcher") || path.contains("sniper") || path.contains("cannon"))
                            ? 26.0f : 15.0f;
                    if (gunEst > bestAtk) bestAtk = gunEst;
                } else if (item instanceof ProjectileWeaponItem) {
                    float bowEst = path.contains("crossbow") ? 9.0f : 7.0f;
                    if (bowEst > bestAtk) bestAtk = bowEst;
                }

                // Count best defense if carrying armor inside inventory
                if (item instanceof ArmorItem armorItem) {
                    bestBagArmor += armorItem.getDefense() * 0.25f;
                }
            }

            // Use equipped armor primarily, plus small bonus if strong armor is sitting in bag
            armorPts = Math.max(armorPts, Math.min(20.0f, bestBagArmor));
        }

        // Standard Minecraft-style armor damage reduction (capped at 80% for safety)
        float rawRed = (armorPts * 0.032f) + (toughness * 0.015f);
        this.playerBestAtk = bestAtk;
        this.playerArmorPts = armorPts;
        this.playerDmgReduction = Mth.clamp(rawRed, 0.0f, 0.80f);
        this.playerMaxHp = maxHp;
        this.hasGunInInventory = foundGun;
    }

    private String formatTagLabel(String rawPath) {
        String clean = rawPath.replace('_', ' ').replace('-', ' ').trim();
        if (clean.isEmpty()) return "Mod";
        String[] parts = clean.split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) sb.append(p.substring(1).toLowerCase(Locale.ROOT));
        }
        String res = sb.toString();
        return res.length() > 12 ? res.substring(0, 11) + "." : res;
    }

    /**
     * Evaluates whether the player can beat each modded mob using their CURRENT inventory's
     * attack damage & armor/tanking stats:
     * - Green (§a): Easy win / Low Danger
     * - Yellow (§e): Medium Danger (close fight)
     * - Red (§c): High Danger (too dangerous with current gear)
     */
    private String getMobTierTag(ResourceLocation mobId, boolean checked) {
        return tierCache.computeIfAbsent(mobId, id -> {
            String tierLabel = resolveTierLabel(id);

            // Live mob stats (maxHealth + attackDamage)
            float mobHp = 20.0f;
            float mobAtk = 2.0f;
            LivingEntity preview = getPreviewEntity(id);
            if (preview != null) {
                try {
                    mobHp = Math.max(1.0f, preview.getMaxHealth());
                    var atkInst = preview.getAttribute(Attributes.ATTACK_DAMAGE);
                    if (atkInst != null) mobAtk = (float) Math.max(0.0, atkInst.getValue());
                } catch (Throwable ignored) {}
            }

            // Compare live Player Attacking & Tanking vs. Mob HP & Damage
            float timeToKillMob = mobHp / Math.max(1.0f, playerBestAtk);
            float effectiveMobDmg = Math.max(0.5f, mobAtk * (1.0f - playerDmgReduction));
            float timeToKillPlayer = playerMaxHp / effectiveMobDmg;
            float fightRatio = timeToKillMob / Math.max(0.1f, timeToKillPlayer);

            String color;
            if (fightRatio <= 0.35f) {
                color = "§a"; // Green: easy win / low danger
            } else if (fightRatio <= 0.85f) {
                color = "§e"; // Yellow: medium danger / close fight
            } else {
                color = "§c"; // Red: high danger / too tough with current gear
            }
            return " " + color + "[" + tierLabel + "]";
        });
    }

    private void sendSaveAndClose() {
        PacketDistributor.sendToServer(new SaveSpawnerSettingsPayload(
                menu.getBlockPos(),
                draftSize,
                (menu.getCategory() == SpawnerCategory.ALL ? (draftHabitatMask | draftModdedHabitatMask) : draftHabitatMask),
                draftBlacklist,
                draftDelayTicks,
                draftMobsPerWave,
                draftWarmupTicks,
                draftSoundEnabled,
                draftSpawnLimit,
                draftAutoKillTicks,
                draftAutoKillWithLoot,
                draftMobCanMove,
                draftMobCanAttack,
                draftSpawnYOffset,
                draftHpMode,
                draftAutoCollectLoot,
                draftNeverDespawn,
                draftFireImmune,
                draftXpMultiplier,
                draftMobFormMode,
                draftWaveMode,
                draftAutoKillCount,
                new ArrayList<>(draftSelectedMobs)
        ));
        onClose();
    }

    private String formatMobName(ResourceLocation id) {
        Optional<EntityType<?>> opt = BuiltInRegistries.ENTITY_TYPE.getOptional(id);
        String name = opt.map(t -> t.getDescription().getString()).orElse(id.getPath());
        if (name.length() > 14) {
            return name.substring(0, 13) + "..";
        }
        return name;
    }



    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (currentStep == Step.CHECKLIST && tierDropdownOpen && isModdedChecklist() && button == 0) {
            int dropW = 92;
            int dropX = leftPos + 202 - (dropW - 74);
            int dropY = topPos + 70;
            int rowH = 14;
            int maxShow = Math.min(8, availableTiers.size());
            int dropH = maxShow * rowH;

            if (mouseX >= dropX && mouseX <= dropX + dropW && mouseY >= dropY && mouseY < dropY + dropH) {
                int idx = (int) ((mouseY - dropY) / rowH);
                if (idx >= 0 && idx < maxShow) {
                    selectedTierFilter = availableTiers.get(idx);
                    tierDropdownOpen = false;
                    scrollOffset = 0;
                    rebuildFilteredList();
                    rebuildChecklistRowsOnly();
                    refreshWidgets();
                    return true;
                }
            }
            // Clicking outside the dropdown closes it (unless clicking the toggle button itself)
            boolean onToggle = mouseX >= leftPos + 202 && mouseX <= leftPos + 276 && mouseY >= topPos + 53 && mouseY <= topPos + 69;
            if (!onToggle) {
                tierDropdownOpen = false;
            }
        }
        if (currentStep == Step.CHECKLIST && infoPopupMob != null && button == 0) {
            int popX = leftPos + 36;
            int popY = topPos + 78;
            int popW = 228;
            int popH = 88;
            // Click on close [X] button closes popup
            if (mouseX >= popX + popW - 18 && mouseX <= popX + popW - 2 && mouseY >= popY + 2 && mouseY <= popY + 18) {
                infoPopupMob = null;
                return true;
            }
            // Clicking anywhere outside popup dismisses it
            if (mouseX < popX || mouseX > popX + popW || mouseY < popY || mouseY > popY + popH) {
                infoPopupMob = null;
            }
        }
        if (currentStep == Step.CHECKLIST && !tierDropdownOpen && searchQuery != null && !searchQuery.isBlank() && !filteredList.isEmpty() && button == 0) {
            int dropX = leftPos + 14;
            int dropY = topPos + 70;
            int dropW = 240;
            int count = Math.min(MAX_SUGGESTIONS, filteredList.size());
            int dropH = count * LIST_ROW_H;

            if (mouseX >= dropX && mouseX <= dropX + dropW && mouseY >= dropY && mouseY < dropY + dropH) {
                int idx = (int) ((mouseY - dropY) / LIST_ROW_H);
                if (idx >= 0 && idx < count) {
                    SpawnerMenu.ClientMobEntry entry = filteredList.get(idx);
                    if (!draftSelectedMobs.remove(entry.id())) {
                        draftSelectedMobs.add(entry.id());
                    }
                    // Clear search so user can see the updated checklist or immediately search another mob
                    searchQuery = "";
                    if (searchBox != null) {
                        searchBox.setValue("");
                    }
                    scrollOffset = 0;
                    rebuildFilteredList();
                    rebuildChecklistRowsOnly();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (currentStep == Step.SPAWN_LIMIT && spawnLimitBox != null && spawnLimitBox.isFocused()) {
            if (keyCode == 256) { this.onClose(); return true; }
            spawnLimitBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (currentStep == Step.AUTO_KILL_COUNT && autoKillCountBox != null && autoKillCountBox.isFocused()) {
            if (keyCode == 256) { this.onClose(); return true; }
            autoKillCountBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (currentStep == Step.KILL_SELECTED && killSearchBox != null && killSearchBox.isFocused()) {
            if (keyCode == 256) { this.onClose(); return true; }
            killSearchBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (currentStep == Step.PRESETS && presetNameBox != null && presetNameBox.isFocused()) {
            if (keyCode == 256) { this.onClose(); return true; }
            presetNameBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (currentStep == Step.CHECKLIST && searchBox != null && searchBox.isFocused()) {
            if (keyCode == 256) { // Escape closes screen
                this.onClose();
                return true;
            }
            searchBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (currentStep == Step.CHECKLIST && !filteredList.isEmpty()) {
            int maxScroll = Math.max(0, filteredList.size() - VISIBLE_ROWS);
            scrollOffset = Mth.clamp(scrollOffset + (scrollY > 0 ? -1 : 1), 0, maxScroll);
            rebuildChecklistRowsOnly();
            return true;
        }
        if (currentStep == Step.KILL_SELECTED) {
            List<SpawnerMenu.SpawnedMobEntry> aliveFiltered = getFilteredAliveMobs();
            if (!aliveFiltered.isEmpty()) {
                int maxScroll = Math.max(0, aliveFiltered.size() - VISIBLE_ROWS);
                killScrollOffset = Mth.clamp(killScrollOffset + (scrollY > 0 ? -1 : 1), 0, maxScroll);
                rebuildKillRowsOnly();
                return true;
            }
        }
        if (currentStep == Step.STATS_SELECTED && !menu.getSpawnerStats().isEmpty()) {
            int maxScroll = Math.max(0, menu.getSpawnerStats().size() - 5);
            statsScrollOffset = Mth.clamp(statsScrollOffset + (scrollY > 0 ? -1 : 1), 0, maxScroll);
            refreshWidgets();
            return true;
        }
        if (currentStep == Step.PRESETS && !cachedPresets.isEmpty()) {
            int maxScroll = Math.max(0, cachedPresets.size() - 6);
            presetScrollOffset = Mth.clamp(presetScrollOffset + (scrollY > 0 ? -1 : 1), 0, maxScroll);
            refreshWidgets();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        SpawnerCategory cat = menu.getCategory();
        int accent = 0xFF000000 | cat.getAccentColor();

        graphics.fill(x, y, x + PANEL_W, y + PANEL_H, 0xF0181A22);
        graphics.renderOutline(x, y, PANEL_W, PANEL_H, accent);
        graphics.fill(x + 1, y + 1, x + PANEL_W - 1, y + 28, 0xFF232734);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        SpawnerCategory cat = menu.getCategory();
        graphics.drawString(font, title, 10, 10, cat.getAccentColor(), false);

        String statusText;
        int statusColor;
        if (!menu.isPowered()) {
            statusText = "Lever: OFF (Paused)";
            statusColor = 0xFFFF6666;
        } else if (menu.getWarmupRemainingTicks() > 0) {
            float sec = menu.getWarmupRemainingTicks() / 20.0f;
            statusText = String.format("Warmup: %.1fs", sec);
            statusColor = 0xFFFFCC44;
        } else {
            statusText = "Lever: ON (Active - Day & Night)";
            statusColor = 0xFF55FF88;
        }

        if (currentStep == Step.ROOT) {
            graphics.drawCenteredString(font, "Dimension: " + menu.getDimensionId(), PANEL_W / 2, 33, 0xFFD0D8E8);
            graphics.drawCenteredString(font, cat.getDisplayName() + " | Area: " + draftSize + "x" + draftSize, PANEL_W / 2, 46, 0xFFB0C0D8);
            graphics.drawCenteredString(font, statusText, PANEL_W / 2, 58, statusColor);
        } else if (currentStep == Step.COPY_PASTE) {
            graphics.drawCenteredString(font, "Copy / Paste Spawner Settings", PANEL_W / 2, 48, 0xFFE8EEF8);
            graphics.drawCenteredString(font, clipboardConfig != null ? "§eClipboard: Ready" : "§7Clipboard: Empty", PANEL_W / 2, 64, 0xFFB0C0D8);
            if (!copyPasteStatus.isEmpty()) {
                graphics.drawCenteredString(font, copyPasteStatus, PANEL_W / 2, 160, 0xFF55FF88);
            }
        } else if (currentStep == Step.SPAWN_LIMIT) {
            graphics.drawCenteredString(font, "Spawn Limit (Per Redstone Cycle)", PANEL_W / 2, 38, 0xFFE8EEF8);
            String cur = draftSpawnLimit > 0 ? "§eCurrent Limit: " + draftSpawnLimit + " mobs" : "§bCurrent Limit: Unlimited (∞)";
            graphics.drawCenteredString(font, cur, PANEL_W / 2, 56, 0xFFFFFFFF);
            graphics.drawCenteredString(font, "§7OFF -> ON redstone restarts the count", PANEL_W / 2, 172, 0xFFB0C0D8);
        } else if (currentStep == Step.STATS_MENU) {
            graphics.drawCenteredString(font, "§aSpawner Statistics (This Block)", PANEL_W / 2, 48, 0xFFE8EEF8);
            graphics.drawCenteredString(font, "Choose total or selected mob stats.", PANEL_W / 2, 64, 0xFFB0C0D8);
        } else if (currentStep == Step.STATS_TOTAL) {
            int tAlive = 0, tDead = 0, tTotal = 0;
            for (SpawnerMenu.MobStatEntry e : menu.getSpawnerStats()) {
                tAlive += e.alive();
                tDead += e.dead();
                tTotal += e.total();
            }
            graphics.drawCenteredString(font, "§aTotal Mob Statistics", PANEL_W / 2, 44, 0xFFE8EEF8);
            graphics.drawCenteredString(font, "§aAlive: " + tAlive, PANEL_W / 2, 76, 0xFF55FF88);
            graphics.drawCenteredString(font, "§cDead: " + tDead, PANEL_W / 2, 98, 0xFFFF6666);
            graphics.drawCenteredString(font, "§eTotal Spawned: " + tTotal, PANEL_W / 2, 120, 0xFFFFCC44);
        } else if (currentStep == Step.STATS_SELECTED) {
            int sAlive = 0, sDead = 0, sTotal = 0;
            for (SpawnerMenu.MobStatEntry e : menu.getSpawnerStats()) {
                if (statsSelectedMobs.contains(e.id())) {
                    sAlive += e.alive();
                    sDead += e.dead();
                    sTotal += e.total();
                }
            }
            graphics.drawCenteredString(font,
                    "§aAlive: " + sAlive + "  §cDead: " + sDead + "  §eTotal: " + sTotal,
                    PANEL_W / 2, 38, 0xFFFFFFFF);
            graphics.drawCenteredString(font, "§7Tick mobs below to filter stats:", PANEL_W / 2, 52, 0xFFB0C0D8);
            if (menu.getSpawnerStats().isEmpty()) {
                graphics.drawCenteredString(font, "No mobs spawned yet from this block.", PANEL_W / 2, 118, 0xFFBBBBBB);
            }
        } else if (currentStep == Step.BEHAVIOR) {
            graphics.drawCenteredString(font, "§dMob Behavior Controls", PANEL_W / 2, 44, 0xFFE8EEF8);
            graphics.drawCenteredString(font, "§7When Move is OFF, water buckets & knockback", PANEL_W / 2, 152, 0xFFB0C0D8);
            graphics.drawCenteredString(font, "§7can still push mobs normally!", PANEL_W / 2, 165, 0xFFB0C0D8);
        } else if (currentStep == Step.ADVANCED) {
            graphics.drawCenteredString(font, "§eAdvanced Spawner Options", PANEL_W / 2, 36, 0xFFE8EEF8);
            String ySign = draftSpawnYOffset > 0 ? "+" : "";
            graphics.drawCenteredString(font, "Y-Offset: " + ySign + draftSpawnYOffset + " blocks", PANEL_W / 2, 57, 0xFFFFFFFF);
            graphics.drawCenteredString(font, "§7Use Spawner Remote (right-click) for remote control", PANEL_W / 2, 186, 0xFFB0C0D8);
        } else if (currentStep == Step.AUTO_KILL) {
            graphics.drawCenteredString(font, "§6Auto-Kill Timer", PANEL_W / 2, 44, 0xFFE8EEF8);
            graphics.drawCenteredString(font, "§eInterval: " + formatAutoKill(draftAutoKillTicks), PANEL_W / 2, 64, 0xFFFFFFFF);
        } else if (currentStep == Step.SIZE) {
            graphics.drawCenteredString(font, "Area, Start Delay & Spawn Delay", PANEL_W / 2, 36, 0xFFE8EEF8);
            graphics.drawCenteredString(font, "Area: " + draftSize + "x" + draftSize, PANEL_W / 2, 59, 0xFFFFFFFF);
            graphics.drawCenteredString(font, "Redstone Start Delay (Warmup)", PANEL_W / 2, 80, 0xFFFFCC66);
            graphics.drawCenteredString(font, formatWarmup(draftWarmupTicks), PANEL_W / 2, 97, 0xFFFFFFFF);
            graphics.drawCenteredString(font, "Mob Spawn Delay", PANEL_W / 2, 120, 0xFF99CCFF);
            graphics.drawCenteredString(font, formatDelay(draftDelayTicks), PANEL_W / 2, 137, 0xFFFFFFFF);
            graphics.drawCenteredString(font, "Per Type/Wave: " + draftMobsPerWave, PANEL_W / 2, 175, 0xFFFFFFFF);
        } else if (currentStep == Step.KILL_LOOT_MODE) {
            graphics.drawCenteredString(font, "§cKill Spawned Mobs", PANEL_W / 2, 42, 0xFFFF8888);
            graphics.drawCenteredString(font, "Choose loot mode or auto-kill at count.", PANEL_W / 2, 57, 0xFFB0C0D8);
        } else if (currentStep == Step.AUTO_KILL_COUNT) {
            graphics.drawCenteredString(font, "§eAuto-Kill at Mob Count", PANEL_W / 2, 38, 0xFFE8EEF8);
            String cur = draftAutoKillCount > 0 ? "§eTrigger: Kill all at " + draftAutoKillCount + " mobs" : "§7Trigger: OFF (Disabled)";
            graphics.drawCenteredString(font, cur, PANEL_W / 2, 56, 0xFFFFFFFF);
            graphics.drawCenteredString(font, "§7Kills all spawned mobs together when reached", PANEL_W / 2, 172, 0xFFB0C0D8);
        } else if (currentStep == Step.KILL_MENU) {
            String modeTxt = killWithLoot ? "§aMode: With Loot" : "§7Mode: Without Loot";
            graphics.drawCenteredString(font, modeTxt, PANEL_W / 2, 48, 0xFFFFFFFF);
            graphics.drawCenteredString(font, "Only mobs from this spawner are affected.", PANEL_W / 2, 64, 0xFFB0C0D8);
        } else if (currentStep == Step.KILL_SELECTED) {
            int totalAlive = 0;
            for (SpawnerMenu.SpawnedMobEntry e : menu.getAliveSpawnedMobs()) totalAlive += e.count();
            graphics.drawString(font, totalAlive + " alive", 242, 10, 0xFFFFCC66, false);
            graphics.drawString(font, killWithLoot ? "§aWith Loot" : "§7No Loot", 214, 37, 0xFFB0C0D8, false);
            if (menu.getAliveSpawnedMobs().isEmpty()) {
                graphics.drawCenteredString(font, "No mobs currently alive from this block.", PANEL_W / 2, 112, 0xFFBBBBBB);
            }
        } else if (currentStep == Step.PRESETS) {
            graphics.drawString(font, cachedPresets.size() + " saved", 232, 10, 0xFF99EEFF, false);
            if (cachedPresets.isEmpty()) {
                graphics.drawCenteredString(font, "No presets saved yet. Type a name & click Save New!", PANEL_W / 2, 128, 0xFFBBBBBB);
            }
        } else if (currentStep == Step.HABITAT) {
            String habTitle = (cat == SpawnerCategory.CUSTOM)
                    ? "Modded Mobs: Select Habitats"
                    : "Select Habitats to Include";
            graphics.drawCenteredString(font, habTitle, PANEL_W / 2, 38, 0xFFE8EEF8);
        } else if (currentStep == Step.MODDED_HABITAT) {
            graphics.drawCenteredString(font, "§dModded Mobs: Select Habitats", PANEL_W / 2, 44, 0xFFEE88FF);
        } else if (currentStep == Step.CHECKLIST) {
            if (filteredList.isEmpty()) {
                graphics.drawCenteredString(font, "No matching mobs in this dimension.", PANEL_W / 2, 105, 0xFFBBBBBB);
            }
            if (cat == SpawnerCategory.CUSTOM || (cat == SpawnerCategory.ALL && viewingModdedOnly)) {
                String gunMark = hasGunInInventory ? "§d+" : "";
                String gearTxt = String.format("§bATK:%.0f%s DEF:%.0f", playerBestAtk, gunMark, playerArmorPts);
                graphics.drawString(font, gearTxt, 126, 10, 0xFFB8C4D8, false);
            }
            graphics.drawString(font, draftSelectedMobs.size() + " selected", 222, 10, 0xFFB8C4D8, false);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);

        // Draw each mob's icon/picture right beside its name in the checklist rows
        if (currentStep == Step.CHECKLIST) {
            int listTop = topPos + 74;
            for (int row = 0; row < VISIBLE_ROWS; row++) {
                int idx = scrollOffset + row;
                if (idx >= filteredList.size()) break;
                SpawnerMenu.ClientMobEntry entry = filteredList.get(idx);
                int iconX = leftPos + 14;
                int iconY = listTop + row * LIST_ROW_H;
                ItemStack icon = getMobIcon(entry.id());
                if (!icon.isEmpty()) {
                    graphics.renderItem(icon, iconX, iconY);
                } else {
                    // Colored badge fallback when a mob has no registered spawn egg
                    int badgeColor = switch (entry.habitat()) {
                        case LAND -> 0xFF4CAF50;
                        case WATER -> 0xFF2196F3;
                        case AIR -> 0xFFFFC107;
                    };
                    graphics.fill(iconX + 2, iconY + 2, iconX + 14, iconY + 14, badgeColor);
                    String initial = entry.id().getPath().isEmpty() ? "?" : entry.id().getPath().substring(0, 1).toUpperCase(Locale.ROOT);
                    graphics.drawCenteredString(font, initial, iconX + 8, iconY + 4, 0xFF101010);
                }

                // Right side: live 3D mob face/model preview clipped inside a 16x16 frame
                int faceX = leftPos + 252;
                int faceY = listTop + row * LIST_ROW_H;
                graphics.fill(faceX, faceY, faceX + 16, faceY + 16, 0xCC11131A);
                graphics.renderOutline(faceX, faceY, 16, 16, 0xFF4A5568);

                LivingEntity preview = getPreviewEntity(entry.id());
                if (preview != null) {
                    try {
                        float maxDim = Math.max(preview.getBbWidth(), preview.getBbHeight());
                        int scale = Mth.clamp((int) (13.0f / Math.max(0.45f, maxDim)), 3, 14);
                        // Slight downward shift puts the mob's face/head neatly inside the 16x16 box
                        float yOffset = preview.getBbHeight() * 0.12f;
                        graphics.enableScissor(faceX + 1, faceY + 1, faceX + 15, faceY + 15);
                        InventoryScreen.renderEntityInInventoryFollowsMouse(
                                graphics,
                                faceX + 1, faceY + 1, faceX + 15, faceY + 15,
                                scale, yOffset,
                                faceX + 8, faceY + 6,
                                preview
                        );
                        graphics.disableScissor();
                    } catch (Throwable ignored) {
                        failedPreviewEntities.add(entry.id());
                    }
                } else {
                    String initial = entry.id().getPath().isEmpty() ? "?" : entry.id().getPath().substring(0, 1).toUpperCase(Locale.ROOT);
                    graphics.drawCenteredString(font, initial, faceX + 8, faceY + 4, 0xFFB0C0D8);
                }
            }
        }

        // Draw Spawn Egg icon (left) and 16x16 live 3D mob face preview (right) for KILL_SELECTED
        if (currentStep == Step.KILL_SELECTED) {
            List<SpawnerMenu.SpawnedMobEntry> aliveList = getFilteredAliveMobs();
            int listTop = topPos + 72;
            for (int row = 0; row < VISIBLE_ROWS; row++) {
                int idx = killScrollOffset + row;
                if (idx >= aliveList.size()) break;
                SpawnerMenu.SpawnedMobEntry entry = aliveList.get(idx);
                int iconX = leftPos + 14;
                int iconY = listTop + row * LIST_ROW_H;
                ItemStack icon = getMobIcon(entry.id());
                if (!icon.isEmpty()) {
                    graphics.renderItem(icon, iconX, iconY);
                } else {
                    graphics.fill(iconX + 2, iconY + 2, iconX + 14, iconY + 14, 0xFFEF5350);
                    String initial = entry.id().getPath().isEmpty() ? "?" : entry.id().getPath().substring(0, 1).toUpperCase(Locale.ROOT);
                    graphics.drawCenteredString(font, initial, iconX + 8, iconY + 4, 0xFF101010);
                }

                int faceX = leftPos + 252;
                int faceY = listTop + row * LIST_ROW_H;
                graphics.fill(faceX, faceY, faceX + 16, faceY + 16, 0xCC11131A);
                graphics.renderOutline(faceX, faceY, 16, 16, 0xFF4A5568);

                LivingEntity preview = getPreviewEntity(entry.id());
                if (preview != null) {
                    try {
                        float maxDim = Math.max(preview.getBbWidth(), preview.getBbHeight());
                        int scale = Mth.clamp((int) (13.0f / Math.max(0.45f, maxDim)), 3, 14);
                        float yOffset = preview.getBbHeight() * 0.12f;
                        graphics.enableScissor(faceX + 1, faceY + 1, faceX + 15, faceY + 15);
                        InventoryScreen.renderEntityInInventoryFollowsMouse(
                                graphics,
                                faceX + 1, faceY + 1, faceX + 15, faceY + 15,
                                scale, yOffset,
                                faceX + 8, faceY + 6,
                                preview
                        );
                        graphics.disableScissor();
                    } catch (Throwable ignored) {
                        failedPreviewEntities.add(entry.id());
                    }
                } else {
                    String initial = entry.id().getPath().isEmpty() ? "?" : entry.id().getPath().substring(0, 1).toUpperCase(Locale.ROOT);
                    graphics.drawCenteredString(font, initial, faceX + 8, faceY + 4, 0xFFB0C0D8);
                }
            }
        }

        // Floating live autocomplete suggestion dropdown beneath the search bar
        if (currentStep == Step.CHECKLIST && !tierDropdownOpen && searchQuery != null && !searchQuery.isBlank() && !filteredList.isEmpty()) {
            int dropX = leftPos + 14;
            int dropY = topPos + 70;
            int dropW = 240;
            int count = Math.min(MAX_SUGGESTIONS, filteredList.size());
            int dropH = count * LIST_ROW_H;

            graphics.pose().pushPose();
            graphics.pose().translate(0.0f, 0.0f, 200.0f);

            // Sleek dark dropdown panel with cyan border
            graphics.fill(dropX - 1, dropY - 1, dropX + dropW + 1, dropY + dropH + 1, 0xFF38BDF8);
            graphics.fill(dropX, dropY, dropX + dropW, dropY + dropH, 0xF8131620);

            for (int i = 0; i < count; i++) {
                SpawnerMenu.ClientMobEntry entry = filteredList.get(i);
                int rowY = dropY + i * LIST_ROW_H;
                boolean hovered = mouseX >= dropX && mouseX <= dropX + dropW && mouseY >= rowY && mouseY < rowY + LIST_ROW_H;
                if (hovered) {
                    graphics.fill(dropX, rowY, dropX + dropW, rowY + LIST_ROW_H, 0xFF25324B);
                }

                // Left: Spawn Egg icon (or colored fallback badge)
                ItemStack icon = getMobIcon(entry.id());
                int eggX = dropX + 2;
                int eggY = rowY + 1;
                if (!icon.isEmpty()) {
                    graphics.renderItem(icon, eggX, eggY);
                } else {
                    int badgeColor = switch (entry.habitat()) {
                        case LAND -> 0xFF4CAF50;
                        case WATER -> 0xFF2196F3;
                        case AIR -> 0xFFFFC107;
                    };
                    graphics.fill(eggX + 2, eggY + 2, eggX + 14, eggY + 14, badgeColor);
                }

                // Middle: Tick/Cross + Mob Name + Mod/Tier
                boolean checked = draftSelectedMobs.contains(entry.id());
                String name = formatMobName(entry.id());
                boolean isModdedMob = !"minecraft".equals(entry.id().getNamespace());
                String modSuffix = isModdedMob ? " §7[" + entry.id().getNamespace() + "]" : "";
                String tierTag = (isModdedMob && (menu.getCategory() == SpawnerCategory.CUSTOM
                        || (menu.getCategory() == SpawnerCategory.ALL && viewingModdedOnly)))
                        ? getMobTierTag(entry.id(), checked)
                        : "";
                String line = (checked ? "§a✓ " : "§c✗ §7") + name + modSuffix + tierTag;
                graphics.drawString(font, line, dropX + 22, rowY + 5, 0xFFFFFFFF, false);

                // Right: Live 16x16 mob face/model preview
                int faceX = dropX + dropW - 18;
                int faceY = rowY + 1;
                graphics.fill(faceX, faceY, faceX + 16, faceY + 16, 0xCC0D1017);
                graphics.renderOutline(faceX, faceY, 16, 16, 0xFF4A5568);
                LivingEntity preview = getPreviewEntity(entry.id());
                if (preview != null) {
                    try {
                        float maxDim = Math.max(preview.getBbWidth(), preview.getBbHeight());
                        int scale = Mth.clamp((int) (13.0f / Math.max(0.45f, maxDim)), 3, 14);
                        float yOffset = preview.getBbHeight() * 0.12f;
                        graphics.enableScissor(faceX + 1, faceY + 1, faceX + 15, faceY + 15);
                        InventoryScreen.renderEntityInInventoryFollowsMouse(
                                graphics,
                                faceX + 1, faceY + 1, faceX + 15, faceY + 15,
                                scale, yOffset,
                                faceX + 8, faceY + 6,
                                preview
                        );
                        graphics.disableScissor();
                    } catch (Throwable ignored) {
                        failedPreviewEntities.add(entry.id());
                    }
                }
            }

            graphics.pose().popPose();
        }

        // Floating Dynamic Tier Filter Dropdown (beside Search Bar, Modded checklists only)
        if (currentStep == Step.CHECKLIST && tierDropdownOpen && isModdedChecklist() && !availableTiers.isEmpty()) {
            int dropW = 92;
            int dropX = leftPos + 202 - (dropW - 74);
            int dropY = topPos + 70;
            int rowH = 14;
            int maxShow = Math.min(8, availableTiers.size());
            int dropH = maxShow * rowH;

            graphics.pose().pushPose();
            graphics.pose().translate(0.0f, 0.0f, 250.0f);

            graphics.fill(dropX - 1, dropY - 1, dropX + dropW + 1, dropY + dropH + 1, 0xFF38BDF8);
            graphics.fill(dropX, dropY, dropX + dropW, dropY + dropH, 0xF8131620);

            for (int i = 0; i < maxShow; i++) {
                String tierOpt = availableTiers.get(i);
                int rowY = dropY + i * rowH;
                boolean hovered = mouseX >= dropX && mouseX <= dropX + dropW && mouseY >= rowY && mouseY < rowY + rowH;
                boolean active = tierOpt.equals(selectedTierFilter);
                if (hovered) {
                    graphics.fill(dropX, rowY, dropX + dropW, rowY + rowH, 0xFF25324B);
                } else if (active) {
                    graphics.fill(dropX, rowY, dropX + dropW, rowY + rowH, 0xFF1D2940);
                }
                String label = "ALL".equals(tierOpt) ? "All Tiers" : tierOpt;
                String prefix = active ? "§a✓ " : "§7  ";
                graphics.drawString(font, prefix + label, dropX + 4, rowY + 3, 0xFFFFFFFF, false);
            }

            graphics.pose().popPose();
        }

        // #2 Clickable "i" Button Info Popup Card
        if (currentStep == Step.CHECKLIST && infoPopupMob != null) {
            int popX = leftPos + 36;
            int popY = topPos + 78;
            int popW = 228;
            int popH = 88;

            String dispName = BuiltInRegistries.ENTITY_TYPE.getOptional(infoPopupMob.id())
                    .map(et -> et.getDescription().getString()).orElse(infoPopupMob.id().getPath());
            float mobHp = 20.0f;
            float mobAtk = 0.0f;
            LivingEntity preview = getPreviewEntity(infoPopupMob.id());
            if (preview != null) {
                try {
                    mobHp = preview.getMaxHealth();
                    var a = preview.getAttribute(Attributes.ATTACK_DAMAGE);
                    if (a != null) mobAtk = (float) a.getValue();
                } catch (Throwable ignored) {}
            }
            int estHits = Math.max(1, (int) Math.ceil(mobHp / Math.max(1.0f, playerBestAtk)));

            graphics.pose().pushPose();
            graphics.pose().translate(0.0f, 0.0f, 300.0f);

            graphics.fill(popX - 2, popY - 2, popX + popW + 2, popY + popH + 2, 0xFF38BDF8);
            graphics.fill(popX, popY, popX + popW, popY + popH, 0xFA141824);
            graphics.fill(popX, popY, popX + popW, popY + 18, 0xFF222B3F);

            graphics.drawString(font, "§f" + dispName, popX + 8, popY + 5, 0xFFFFFFFF, false);
            graphics.drawString(font, "§c×", popX + popW - 12, popY + 5, 0xFFFF6666, false);

            graphics.drawString(font, "§7Mod: §b" + infoPopupMob.id().getNamespace(), popX + 8, popY + 26, 0xFFD0D8E8, false);
            graphics.drawString(font, "§7Habitat: §e" + infoPopupMob.habitat().getDisplayName(), popX + 8, popY + 40, 0xFFD0D8E8, false);
            graphics.drawString(font, String.format("§aHP: %.0f  §7|  §cATK: %.1f", mobHp, mobAtk), popX + 8, popY + 54, 0xFFD0D8E8, false);
            graphics.drawString(font, String.format("§dEst. ~%d hits with your gear (ATK %.0f)", estHits, playerBestAtk), popX + 8, popY + 68, 0xFFD0D8E8, false);

            graphics.pose().popPose();
        }

        renderTooltip(graphics, mouseX, mouseY);
    }
}
