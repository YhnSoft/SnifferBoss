package cn.yhnsoft.client;

import cn.yhnsoft.snifferboss.SnifferBoss;
import cn.yhnsoft.entity.SnifferBossEntity;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

@Mod.EventBusSubscriber(modid = SnifferBoss.MOD_ID, value = Dist.CLIENT)
public final class SnifferBossBar {
    private static final int WIDTH = 182;
    private static final int HEIGHT = 9;
    private static final int BORDER = 2;
    private static final int INNER_WIDTH = WIDTH - BORDER * 2;
    private static final int GREEN = 0xFF2C734D;
    private static final int DARK_GREEN = 0xFF134733;
    private static final int RED = 0xFF93311D;
    private static final int EMPTY = 0xFF241511;
    private static final int SPOT_HIGHLIGHT = 0x298860;
    private static final int SPOT_SHADOW = 0x1D5D3C;
    private static final int VINE_LEAF = 0x858B4E;
    private static final int SEED_HIGHLIGHT = 0xD3BA54;
    private static final int SEED_GOLD = 0xADA452;
    private static final int SEED_SHADOW = 0x776D46;
    private static final int SPOT_SPACING = 28;
    private static final int SPOT_MILLIS_PER_PIXEL = 80;

    // Both vines are drawn from the outer tip toward the edge of the bar.
    private static final String[] LEFT_VINE = {
            ".......ab........",
            "......abk........",
            ".......ds........",
            "........dg.....dd",
            "..o......dg...dgd",
            ".ohd......dggggsd",
            "..dg....dggsssddd",
            "...dgggdggd......",
            "....ddsd..dgd....",
            "....ds.....dgd...",
            "...dg.......dbka.",
            "..bgd........bba.",
            "..ka..........k.."
    };
    private static final String[] RIGHT_VINE = {
            "............o....",
            "..a........ohd...",
            ".abk........dg...",
            "..sd.........dgd.",
            "...dg.....dgggssd",
            "....dggggggsssddd",
            ".....dddggd....dd",
            "........dgd......",
            ".........dg...o..",
            "..........dg.ohd.",
            "...........dggd..",
            "............dbk..",
            "............bak..",
            ".............k..."
    };

    // Stepped silhouettes with lighter tops and darker edges, like markings on an eggshell.
    private static final String[][] SPOT_SHAPES = {
            {
                    "  hhg  ",
                    " hgggg ",
                    "gggggss",
                    " ssss  "
            },
            {
                    " hh    ",
                    "hgggg  ",
                    " sggggs",
                    "   sss "
            },
            {
                    "    hh  ",
                    " hggggg ",
                    "gggggsss",
                    " ss     "
            },
            {
                    " hh  ",
                    "hggg ",
                    " sggs"
            }
    };

    private SnifferBossBar() {
    }

    @SubscribeEvent
    @SuppressWarnings("deprecation") // Batch the pixel quads with Minecraft 1.20.1's GUI buffer.
    public static void render(CustomizeGuiOverlayEvent.BossEventProgress event) {
        LerpingBossEvent boss = event.getBossEvent();
        if (!(boss.getName().getContents() instanceof TranslatableContents title)
                || !SnifferBossEntity.BOSS_BAR_TITLE.equals(title.getKey())) {
            return;
        }

        event.setCanceled(true);
        GuiGraphics graphics = event.getGuiGraphics();
        int x = event.getX();
        int y = event.getY();
        int fillX = x + BORDER;
        int fillY = y + BORDER;
        int fillHeight = HEIGHT - BORDER * 2;
        float health = Mth.clamp(boss.getProgress(), 0.0F, 1.0F);
        int fillWidth = health > 0.0F ? Math.max(1, Math.round(INNER_WIDTH * health)) : 0;

        graphics.drawManaged(() -> {
            graphics.fill(x, y, x + WIDTH, y + HEIGHT, DARK_GREEN);
            graphics.fill(x + 1, y + 1, x + WIDTH - 1, y + HEIGHT - 1, GREEN);
            graphics.fill(fillX, fillY, x + WIDTH - BORDER, y + HEIGHT - BORDER, EMPTY);
            if (fillWidth > 0) {
                graphics.fill(fillX, fillY, fillX + fillWidth, fillY + fillHeight, RED);
                drawSpots(graphics, boss.getId(), fillX, fillY, fillWidth, fillHeight);
            }

            int vineY = y - 3;
            int screenWidth = graphics.guiWidth();
            drawPixels(graphics, LEFT_VINE, false, x - LEFT_VINE[0].length(), vineY, 0, screenWidth, 0xFF000000);
            drawPixels(graphics, RIGHT_VINE, true, x + WIDTH, vineY, 0, screenWidth, 0xFF000000);
        });

        graphics.drawCenteredString(Minecraft.getInstance().font, boss.getName(), x + WIDTH / 2, y - 9, 0xC5DFB8);
    }

    private static void drawSpots(GuiGraphics graphics, UUID id, int x, int y, int width, int height) {
        long seed = id.getMostSignificantBits() ^ id.getLeastSignificantBits();
        long travel = Util.getMillis() / SPOT_MILLIS_PER_PIXEL + Math.floorMod(seed, SPOT_SPACING);
        // Keep a patch in view even when only a sliver of health remains.
        int spacing = Math.min(SPOT_SPACING, width);
        int offset = Math.floorMod(travel, spacing);
        long spotIndex = Math.floorDiv(travel, spacing) + 1;

        for (int spotX = x + offset - spacing; spotX < x + width; spotX += spacing, spotIndex--) {
            // Keep the same shape and row as each patch moves across the bar.
            RandomSource random = RandomSource.create(seed ^ (spotIndex * 0x9E3779B97F4A7C15L));
            String[] shape = SPOT_SHAPES[random.nextInt(SPOT_SHAPES.length)];
            boolean mirrored = random.nextBoolean();
            int spotY = y + random.nextInt(height - shape.length + 1);
            drawPixels(graphics, shape, mirrored, spotX, spotY, x, x + width, 0xFF000000);
        }
    }

    private static void drawPixels(GuiGraphics graphics, String[] shape, boolean mirrored, int x, int y,
                                   int clipLeft, int clipRight, int alpha) {
        for (int row = 0; row < shape.length; row++) {
            String pixels = shape[row];
            for (int col = Math.max(0, clipLeft - x); col < Math.min(pixels.length(), clipRight - x); col++) {
                char shade = pixels.charAt(mirrored ? pixels.length() - 1 - col : col);
                if (shade == ' ' || shade == '.') {
                    continue;
                }
                int rgb = switch (shade) {
                    case 'h' -> SPOT_HIGHLIGHT;
                    case 's' -> SPOT_SHADOW;
                    case 'd' -> DARK_GREEN & 0xFFFFFF;
                    case 'o' -> VINE_LEAF;
                    case 'a' -> SEED_HIGHLIGHT;
                    case 'b' -> SEED_GOLD;
                    case 'k' -> SEED_SHADOW;
                    default -> GREEN & 0xFFFFFF;
                };
                graphics.fill(x + col, y + row, x + col + 1, y + row + 1, alpha | rgb);
            }
        }
    }
}
