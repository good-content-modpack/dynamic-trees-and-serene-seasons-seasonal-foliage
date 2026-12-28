package com.goodcontent.seasonalfoliage.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import static org.junit.jupiter.api.Assertions.*;

class SeasonalMixinGateTest {
    @Test void optionalTargetMustDeclareTheExactStaticFinalField() {
        var type = "Lcom/seibel/distanthorizons/core/wrapperInterfaces/IWrapperFactory;";
        int flags = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL;
        assertTrue(SeasonalMixinGate.supportsWrapperShadow(transformer(type, flags)));
        assertFalse(SeasonalMixinGate.supportsWrapperShadow(transformer(null, flags)));
        assertFalse(SeasonalMixinGate.supportsWrapperShadow(transformer("Ljava/lang/Object;", flags)));
        assertFalse(SeasonalMixinGate.supportsWrapperShadow(transformer(type, Opcodes.ACC_PUBLIC)));
    }

    private byte[] transformer(String field, int flags) {
        var writer = new ClassWriter(0);
        writer.visit(Opcodes.V17,Opcodes.ACC_PUBLIC,"test/Transformer",null,"java/lang/Object",null);
        if (field != null) writer.visitField(flags,"WRAPPER_FACTORY",field,null,null).visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }
}
