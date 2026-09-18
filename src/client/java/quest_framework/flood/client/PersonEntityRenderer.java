package quest_framework.flood.client;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import quest_framework.flood.npc.PersonEntity;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Renders Person mobs with Minecraft's player model and optional account skins. */
public class PersonEntityRenderer extends MobRenderer<PersonEntity, PlayerModel<PersonEntity>> {
    private static final Map<String, ResourceLocation> SKINS = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> SLIM_MODELS = new ConcurrentHashMap<>();
    private static final Set<String> PENDING = ConcurrentHashMap.newKeySet();

    private final PlayerModel<PersonEntity> wideModel;
    private final PlayerModel<PersonEntity> slimModel;

    public PersonEntityRenderer(EntityRendererProvider.Context context) {
        super(context, new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false), 0.45F);
        this.wideModel = this.model;
        this.slimModel = new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        addLayer(new HumanoidArmorLayer<>(
                this,
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()
        ));
        addLayer(new ItemInHandLayer<>(this, context.getItemInHandRenderer()));
    }

    @Override
    public void render(PersonEntity entity, float yaw, float partialTick, PoseStack poses, MultiBufferSource buffers, int light) {
        String skinName = entity.skinName();
        boolean slim = skinName.isBlank()
                ? "slim".equals(DefaultPlayerSkin.getSkinModelName(entity.getUUID()))
                : SLIM_MODELS.getOrDefault(skinName.toLowerCase(), false);
        this.model = slim ? slimModel : wideModel;
        super.render(entity, yaw, partialTick, poses, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(PersonEntity entity) {
        String skinName = entity.skinName();
        if (skinName.isBlank()) {
            return DefaultPlayerSkin.getDefaultSkin(entity.getUUID());
        }
        requestSkin(skinName);
        return SKINS.getOrDefault(skinName.toLowerCase(), DefaultPlayerSkin.getDefaultSkin(entity.getUUID()));
    }

    private static void requestSkin(String playerName) {
        String key = playerName.toLowerCase();
        if (!PENDING.add(key)) {
            return;
        }
        GameProfile unresolved = new GameProfile(null, playerName);
        SkullBlockEntity.updateGameprofile(unresolved, resolved ->
                Minecraft.getInstance().getSkinManager().registerSkins(resolved, (type, location, texture) -> {
                    if (type == MinecraftProfileTexture.Type.SKIN) {
                        SKINS.put(key, location);
                        SLIM_MODELS.put(key, "slim".equals(texture.getMetadata("model")));
                    }
                }, true)
        );
    }
}
