package quest_framework.flood.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import quest_framework.flood.client.QuestItemDynamicRenderer;
import quest_framework.flood.item.DummyArmorItem;

@Mixin(HumanoidArmorLayer.class)
public abstract class QuestArmorRenderMixin<T extends LivingEntity, M extends HumanoidModel<T>, A extends HumanoidModel<T>> extends RenderLayer<T, M> {
	public QuestArmorRenderMixin() {
		super(null);
	}

	@Shadow
	protected abstract void setPartVisibility(A model, EquipmentSlot slot);

	@Inject(method = "renderArmorPiece", at = @At("HEAD"), cancellable = true)
	private void renderQuestArmorPiece(PoseStack poseStack, MultiBufferSource bufferSource, T livingEntity, EquipmentSlot slot, int light, A model, CallbackInfo ci) {
		ItemStack stack = livingEntity.getItemBySlot(slot);
		if (stack.getItem() instanceof DummyArmorItem) {
			ResourceLocation texture = QuestItemDynamicRenderer.INSTANCE.getArmorTexture(stack, slot);
			if (texture != null) {
				getParentModel().copyPropertiesTo(model);
				setPartVisibility(model, slot);
				VertexConsumer vertexConsumer = ItemRenderer.getArmorFoilBuffer(bufferSource, RenderType.armorCutoutNoCull(texture), false, stack.hasFoil());
				model.renderToBuffer(poseStack, vertexConsumer, light, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
				ci.cancel();
			}
		}
	}
}
