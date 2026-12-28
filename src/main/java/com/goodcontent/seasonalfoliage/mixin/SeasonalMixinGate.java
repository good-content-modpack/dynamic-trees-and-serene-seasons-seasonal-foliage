package com.goodcontent.seasonalfoliage.mixin;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import net.minecraftforge.fml.loading.FMLLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Gate the optional client transformation without loading DH or its shadow types. */
public final class SeasonalMixinGate implements IMixinConfigPlugin {
    public static final String DH_VERSION = "3.4.1";
    private static final String DH_MIXIN = "com.goodcontent.seasonalfoliage.mixin.client.DhSeasonalLeavesMixin";
    private static final String DH_MOD = "distanthorizons";
    private static final String WRAPPER = "Lcom/seibel/distanthorizons/core/wrapperInterfaces/IWrapperFactory;";
    private static volatile boolean dhEnabled;

    public static boolean dhEnabled() { return dhEnabled; }

    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!DH_MIXIN.equals(mixinClassName)) return true;
        var loading = FMLLoader.getLoadingModList();
        var info = loading == null ? null : loading.getModFileById(DH_MOD);
        if (info == null || info.getMods().stream().noneMatch(mod -> DH_MOD.equals(mod.getModId())
                && DH_VERSION.equals(mod.getVersion().toString()))) return false;
        try (var stream = Files.newInputStream(info.getFile().findResource(targetClassName.replace('.','/')+".class"))) {
            if (supportsWrapperShadow(stream.readAllBytes())) {
                dhEnabled = true;
                return true;
            }
        } catch (IOException | RuntimeException unreadable) {
            com.mojang.logging.LogUtils.getLogger().warn("Cannot check optional Distant Horizons seasonal transformer",unreadable);
            return false;
        }
        com.mojang.logging.LogUtils.getLogger().warn("Skipping optional Distant Horizons integration: incompatible wrapper factory");
        return false;
    }

    static boolean supportsWrapperShadow(byte[] bytes) {
        var target = new ClassNode();
        new ClassReader(bytes).accept(target,ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        int flags = Opcodes.ACC_STATIC | Opcodes.ACC_FINAL;
        return target.fields.stream().anyMatch(field -> field.name.equals("WRAPPER_FACTORY") && WRAPPER.equals(field.desc)
                && (field.access & flags) == flags);
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets,Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String name,ClassNode node,String mixin,IMixinInfo info) {}
    @Override public void postApply(String name,ClassNode node,String mixin,IMixinInfo info) {}
}
