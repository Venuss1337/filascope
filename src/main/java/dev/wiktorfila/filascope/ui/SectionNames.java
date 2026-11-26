package dev.wiktorfila.filascope.ui;

import dev.wiktorfila.filascope.profiling.Profiler;

final class SectionNames {
    private SectionNames() {}

    static String label(Profiler.Section section) {
        return switch (section) {
            case CLIENT_TICK -> "Client tick";
            case WORLD -> "World render";
            case ENTITY_SUBMIT -> "Entity submit";
            case PARTICLE_SUBMIT -> "Particle submit";
            case CHUNK_PREPARE -> "Chunk prepare";
            case TERRAIN_UPLOAD -> "Terrain upload";
            case GUI_EXTRACT -> "GUI extract";
            case GUI_DRAW -> "GUI draw";
        };
    }

    static String detail(Profiler.Section section) {
        return switch (section) {
            case CLIENT_TICK -> "Executed Minecraft.tick() calls";
            case WORLD -> "GameRenderer.renderLevel, including nested work";
            case ENTITY_SUBMIT -> "CPU submission of entities to vanilla passes";
            case PARTICLE_SUBMIT -> "CPU submission of particles";
            case CHUNK_PREPARE -> "Section scheduling on the render thread";
            case TERRAIN_UPLOAD -> "Terrain buffer uploads on the render thread";
            case GUI_EXTRACT -> "HUD and screen extraction, including FilaScope";
            case GUI_DRAW -> "GUI draw preparation and submission";
        };
    }
}
