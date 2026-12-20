package org.admany.lc2h.mixin.accessor.minecraft;

import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import java.util.List;

@Mixin(StructureTemplate.class)
public interface StructureTemplatePreviewAccessor {
    @Accessor("palettes") List<StructureTemplate.Palette> lc2h$previewPalettes();
}
