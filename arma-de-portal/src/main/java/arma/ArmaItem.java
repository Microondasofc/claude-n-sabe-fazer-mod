package arma;

import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

public class ArmaItem extends Item {
    /** Comando do Infinite Dimensions. Se o seu for diferente, mude aqui. */
    private static final String COMANDO_WARP = "warp %s";

    private record Parede(ServerLevel mundo, Vec3 centro, Vec3 normal) {}
    private record Viagem(ServerLevel origem, Vec3 posicao, float yaw, float pitch, Parede parede, int limite) {}

    private static final Set<UUID> modoRick = new HashSet<>();
    private static final Map<UUID, Parede> azul = new HashMap<>();
    private static final Map<UUID, Viagem> viagens = new HashMap<>();

    public ArmaItem(Properties props) { super(props); }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!(player instanceof ServerPlayer p)) return InteractionResultHolder.success(stack);
        UUID id = p.getUUID();

        if (p.isShiftKeyDown()) {
            if (!modoRick.remove(id)) modoRick.add(id);
            avisar(p, modoRick.contains(id) ? "Modo RICK" : "Modo PORTAL");
            return InteractionResultHolder.success(stack);
        }

        Parede parede = mirar(p);
        if (parede == null) {
            avisar(p, "Mire numa parede (chao e teto ainda nao funcionam)");
        } else if (modoRick.contains(id)) {
            abrirDimensao(p, parede);
        } else {
            abrirPar(p, parede);
        }
        p.getCooldowns().addCooldown(this, 20);
        return InteractionResultHolder.success(stack);
    }

    private static Parede mirar(ServerPlayer p) {
        HitResult hit = p.pick(48, 0, false);
        if (!(hit instanceof BlockHitResult bloco) || hit.getType() != HitResult.Type.BLOCK) return null;
        Direction face = bloco.getDirection();
        if (face.getAxis() == Direction.Axis.Y) return null;
        Vec3 n = new Vec3(face.getStepX(), 0, face.getStepZ());
        var pos = bloco.getBlockPos();
        Vec3 centro = new Vec3(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5).add(n.scale(0.51));
        return new Parede(p.serverLevel(), centro, n);
    }

    /** Primeiro tiro marca o azul, o segundo marca o laranja e liga os dois. */
    private static void abrirPar(ServerPlayer p, Parede nova) {
        Parede a = azul.remove(p.getUUID());
        if (a == null) {
            azul.put(p.getUUID(), nova);
            avisar(p, "Ponto AZUL marcado");
            return;
        }
        String tag = "arma_par_" + p.getUUID().toString().substring(0, 8);
        apagar(p, tag);
        criarPortal(p, a, nova, tag);
        criarPortal(p, nova, a, tag);
        avisar(p, "Portais ligados");
    }

    /** Vai ate uma dimensao nova, anota o lugar, volta e abre o portal para la. */
    private static void abrirDimensao(ServerPlayer p, Parede parede) {
        if (viagens.containsKey(p.getUUID())) return;
        viagens.put(p.getUUID(), new Viagem(p.serverLevel(), p.position(), p.getYRot(), p.getXRot(),
                parede, p.server.getTickCount() + 200));
        String nome = "rick" + p.getRandom().nextInt(1_000_000_000);
        rodar(p, String.format(COMANDO_WARP, nome));
        avisar(p, "Procurando dimensao...");
    }

    static void tick(MinecraftServer server) {
        var it = viagens.entrySet().iterator();
        while (it.hasNext()) {
            var entrada = it.next();
            Viagem v = entrada.getValue();
            ServerPlayer p = server.getPlayerList().getPlayer(entrada.getKey());
            if (p == null) { it.remove(); continue; }
            if (p.serverLevel() == v.origem()) {
                if (server.getTickCount() > v.limite()) {
                    avisar(p, "Nao deu: confira o Infinite Dimensions e o COMANDO_WARP");
                    it.remove();
                }
                continue;
            }
            ServerLevel destino = p.serverLevel();
            Vec3 chegada = p.position();
            p.teleportTo(v.origem(), v.posicao().x, v.posicao().y, v.posicao().z, v.yaw(), v.pitch());

            Parede ida = v.parede();
            Parede volta = new Parede(destino, chegada.add(0, 1, 0), ida.normal().scale(-1));
            String tag = "arma_rick_" + p.getUUID().toString().substring(0, 8);
            apagar(p, tag);
            criarPortal(p, ida, volta, tag);
            criarPortal(p, volta, ida, tag);
            avisar(p, "Portal aberto: " + destino.dimension().location());
            it.remove();
        }
    }

    /** Cria um portal do Immersive Portals por comando (1 bloco de largura, 2 de altura). */
    private static void criarPortal(ServerPlayer p, Parede de, Parede para, String tag) {
        Vec3 n = de.normal();
        Vec3 largura = new Vec3(0, 1, 0).cross(n);
        // gira a visao: quem entra em "de" sai olhando para fora de "para"
        double giro = Math.atan2(para.normal().x, para.normal().z) - Math.atan2(-n.x, -n.z);
        String nbt = String.format(Locale.ROOT,
                "{Tags:[\"%s\"],width:1.0d,height:2.0d,"
                + "axisWX:%fd,axisWY:0.0d,axisWZ:%fd,axisHX:0.0d,axisHY:1.0d,axisHZ:0.0d,"
                + "dimensionTo:\"%s\",destinationX:%fd,destinationY:%fd,destinationZ:%fd,"
                + "rotationA:0.0d,rotationB:%fd,rotationC:0.0d,rotationD:%fd}",
                tag, largura.x, largura.z,
                para.mundo().dimension().location(), para.centro().x, para.centro().y, para.centro().z,
                Math.sin(giro / 2), Math.cos(giro / 2));
        rodar(p, String.format(Locale.ROOT, "execute in %s run summon immersive_portals:portal %f %f %f %s",
                de.mundo().dimension().location(), de.centro().x, de.centro().y, de.centro().z, nbt));
    }

    private static void apagar(ServerPlayer p, String tag) {
        rodar(p, "kill @e[type=immersive_portals:portal,tag=" + tag + "]");
    }

    private static void rodar(ServerPlayer p, String comando) {
        p.server.getCommands().performPrefixedCommand(
                p.createCommandSourceStack().withPermission(4).withSuppressedOutput(), comando);
    }

    private static void avisar(ServerPlayer p, String texto) {
        p.displayClientMessage(Component.literal(texto), true);
    }
}
