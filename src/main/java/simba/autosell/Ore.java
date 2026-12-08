package simba.autosell;

import java.util.List;

/** Ruda: nazwa w GUI, bloki do kopania i przedmioty do sprzedania (drop + blok przy jedwabnym dotyku). */
public enum Ore {
    COAL("Węgiel", List.of("coal_ore", "deepslate_coal_ore"), List.of("coal")),
    COPPER("Miedź", List.of("copper_ore", "deepslate_copper_ore"), List.of("raw_copper")),
    IRON("Żelazo", List.of("iron_ore", "deepslate_iron_ore"), List.of("raw_iron")),
    GOLD("Złoto", List.of("gold_ore", "deepslate_gold_ore"), List.of("raw_gold")),
    LAPIS("Lapis", List.of("lapis_ore", "deepslate_lapis_ore"), List.of("lapis_lazuli")),
    REDSTONE("Redstone", List.of("redstone_ore", "deepslate_redstone_ore"), List.of("redstone")),
    DIAMOND("Diament", List.of("diamond_ore", "deepslate_diamond_ore"), List.of("diamond")),
    EMERALD("Szmaragd", List.of("emerald_ore", "deepslate_emerald_ore"), List.of("emerald")),
    QUARTZ("Kwarc", List.of("nether_quartz_ore"), List.of("quartz")),
    DEBRIS("Pradawne zgliszcza", List.of("ancient_debris"), List.of("ancient_debris"));

    public final String label;
    public final List<String> blocks;
    private final List<String> drops;

    Ore(String label, List<String> blocks, List<String> drops) {
        this.label = label;
        this.blocks = blocks;
        this.drops = drops;
    }

    public boolean sells(String itemId) {
        return drops.contains(itemId) || blocks.contains(itemId);
    }
}
