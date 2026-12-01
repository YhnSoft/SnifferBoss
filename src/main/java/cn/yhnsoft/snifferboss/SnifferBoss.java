package cn.yhnsoft.snifferboss;

import cn.yhnsoft.client.ExecutionSealRenderer;
import cn.yhnsoft.client.SnifferBossRenderer;
import cn.yhnsoft.client.SnifferThrownBlockRenderer;
import cn.yhnsoft.client.WardenPhantomRenderer;
import cn.yhnsoft.entity.ExecutionSeal;
import cn.yhnsoft.entity.SnifferBossEntity;
import cn.yhnsoft.entity.SnifferPhantom;
import cn.yhnsoft.entity.SnifferThrownBlock;
import cn.yhnsoft.entity.WardenPhantom;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

@Mod(SnifferBoss.MOD_ID)
public final class SnifferBoss {
    public static final String MOD_ID = "snifferboss";

    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, MOD_ID);
    private static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MOD_ID);

    public static final RegistryObject<EntityType<SnifferBossEntity>> SNIFFER_BOSS = ENTITY_TYPES.register("sniffer_boss",
            () -> EntityType.Builder.of(SnifferBossEntity::new, MobCategory.CREATURE)
                    .sized(1.9F, 1.75F)
                    .clientTrackingRange(10)
                    .build(MOD_ID + ":sniffer_boss"));

    public static final RegistryObject<EntityType<SnifferPhantom>> SNIFFER_PHANTOM =
            ENTITY_TYPES.register("sniffer_phantom",
                    () -> EntityType.Builder.of(SnifferPhantom::new, MobCategory.MISC)
                            .sized(1.9F, 1.75F)
                            .clientTrackingRange(10)
                            .updateInterval(2)
                            .noSummon()
                            .build(MOD_ID + ":sniffer_phantom"));

    public static final RegistryObject<EntityType<SnifferThrownBlock>> SNIFFER_THROWN_BLOCK =
            ENTITY_TYPES.register("sniffer_thrown_block",
                    () -> EntityType.Builder.of(SnifferThrownBlock::new, MobCategory.MISC)
                            .sized(0.62F, 0.62F)
                            .clientTrackingRange(6)
                            .updateInterval(2)
                            .setShouldReceiveVelocityUpdates(true)
                            .noSave()
                            .noSummon()
                            .build(MOD_ID + ":sniffer_thrown_block"));

    public static final RegistryObject<EntityType<WardenPhantom>> WARDEN_PHANTOM =
            ENTITY_TYPES.register("warden_phantom",
                    () -> EntityType.Builder.of(WardenPhantom::new, MobCategory.MONSTER)
                            .sized(0.9F, 2.9F)
                            .clientTrackingRange(16)
                            .fireImmune()
                            .noSummon()
                            .build(MOD_ID + ":warden_phantom"));

    public static final RegistryObject<EntityType<ExecutionSeal>> EXECUTION_SEAL =
            ENTITY_TYPES.register("execution_seal",
                    () -> EntityType.Builder.of(ExecutionSeal::new, MobCategory.MISC)
                            .sized(0.1F, 0.1F)
                            .clientTrackingRange(10)
                            .updateInterval(2)
                            .noSave()
                            .noSummon()
                            .build(MOD_ID + ":execution_seal"));

    private static final RegistryObject<Item> SNIFFER_BOSS_SPAWN_EGG = ITEMS.register("sniffer_boss_spawn_egg", () -> {
        SpawnEggItem vanillaEgg = (SpawnEggItem) Items.SNIFFER_SPAWN_EGG;
        return new ForgeSpawnEggItem(SNIFFER_BOSS, vanillaEgg.getColor(0), vanillaEgg.getColor(1), new Item.Properties());
    });

    public SnifferBoss(FMLJavaModLoadingContext context) {
        IEventBus modBus = context.getModEventBus();
        ENTITY_TYPES.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(this::registerEntityAttributes);
        modBus.addListener(this::addSpawnEgg);
        MinecraftForge.EVENT_BUS.register(this);
    }

    private void registerEntityAttributes(EntityAttributeCreationEvent event) {
        event.put(SNIFFER_BOSS.get(), SnifferBossEntity.createAttributes().build());
        event.put(SNIFFER_PHANTOM.get(), SnifferPhantom.createAttributes().build());
        event.put(WARDEN_PHANTOM.get(), WardenPhantom.createAttributes().build());
    }

    private void addSpawnEgg(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(SNIFFER_BOSS_SPAWN_EGG);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void applyEncounterDamageRules(LivingDamageEvent event) {
        if (event.getEntity() instanceof SnifferBossEntity boss && !boss.isPhantom()) {
            event.setAmount(boss.limitBossDamage(event.getAmount()));
        } else if (event.getEntity() instanceof WardenPhantom) {
            event.setAmount(Math.min(event.getAmount(), 10.0F));
        } else if (event.getEntity() instanceof ServerPlayer player && event.getAmount() >= player.getHealth()
                && !event.getSource().is(DamageTypes.GENERIC_KILL)) {
            SnifferBossEntity boss = encounterBoss(event.getSource().getEntity());
            if (boss == null) {
                boss = encounterBoss(event.getSource().getDirectEntity());
            }
            if (boss != null && boss.queueLethalExecution(player)) {
                event.setAmount(Math.max(0.0F, player.getHealth() - 1.0F));
            }
        }
    }

    private static SnifferBossEntity encounterBoss(Entity attacker) {
        if (attacker instanceof SnifferPhantom phantom) {
            return phantom.getSummoner();
        }
        if (attacker instanceof WardenPhantom warden) {
            return warden.getSummoner();
        }
        return attacker instanceof SnifferBossEntity boss ? boss : null;
    }

    @SubscribeEvent
    public void suppressWardenPhantomDarkness(MobEffectEvent.Applicable event) {
        if (WardenPhantom.blocksNativeDarkness(event.getEntity(), event.getEffectInstance())) {
            event.setResult(Event.Result.DENY);
        }
    }

    @SubscribeEvent
    public void scaleWardenPhantomSonicDamage(LivingHurtEvent event) {
        if (event.getSource().is(DamageTypes.SONIC_BOOM) && event.getSource().getEntity() instanceof WardenPhantom) {
            event.setAmount(event.getAmount() * (WardenPhantom.SONIC_DAMAGE / 10.0F));
        }
    }

    @SubscribeEvent
    public void protectExecutionTiming(LivingAttackEvent event) {
        if (isExecutionHealthLocked(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void holdExecutionHealth(LivingHealEvent event) {
        if (isExecutionHealthLocked(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    private static boolean isExecutionHealthLocked(LivingEntity entity) {
        return (entity.getVehicle() instanceof ExecutionSeal seal && seal.holds(entity))
                || (entity instanceof ServerPlayer victim && SnifferBossEntity.isAwaitingExecution(victim));
    }

    @SubscribeEvent
    public void holdExecutionTarget(EntityMountEvent event) {
        if (event.isDismounting() && event.getEntityBeingMounted() instanceof ExecutionSeal seal
                && seal.holds(event.getEntityMounting())) {
            event.setCanceled(true);
        }
    }

    @Mod.EventBusSubscriber(modid = MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ClientEvents {
        @SubscribeEvent
        public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(SNIFFER_BOSS.get(), SnifferBossRenderer::new);
            event.registerEntityRenderer(SNIFFER_PHANTOM.get(), SnifferBossRenderer::new);
            event.registerEntityRenderer(SNIFFER_THROWN_BLOCK.get(), SnifferThrownBlockRenderer::new);
            event.registerEntityRenderer(WARDEN_PHANTOM.get(), WardenPhantomRenderer::new);
            event.registerEntityRenderer(EXECUTION_SEAL.get(), ExecutionSealRenderer::new);
        }
    }
}
