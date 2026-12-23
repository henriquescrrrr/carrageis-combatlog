package pt.henrique.combatlog.listener;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.AnimalTamer;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffectType;
import pt.henrique.combatlog.combat.CombatManager;
import pt.henrique.combatlog.config.ConfigManager;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
/**
 * Detects PvP hits and tags both players.
 */
public class CombatListener implements Listener {
    private final CombatManager manager;
    private final ConfigManager config;
    /** Frozen player to the player whose freezing potion is on them. */
    private final Map<UUID, UUID> freezers = new HashMap<>();
    public CombatListener(CombatManager manager, ConfigManager config) {
        this.manager = manager;
        this.config = config;
    }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        Player attacker = resolveAttacker(event);
        if (attacker == null) return;
        tag(attacker, victim);
    }
    /**
     * Freezing (26.4) is the only brewable effect that kills over time, and its damage
     * carries no attacker. Whoever applied it is remembered here and tagged both now and
     * on every tick of freeze damage, so the victim cannot wait out the tag while still
     * dying from the potion.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFreezingChange(EntityPotionEffectEvent event) {
        if (!event.getModifiedType().equals(PotionEffectType.FREEZING)) return;
        if (!(event.getEntity() instanceof Player victim)) return;
        if (event.getNewEffect() == null) {
            freezers.remove(victim.getUniqueId());
            return;
        }
        // A weaker potion leaves the current effect, and its author, in place.
        if (event.getOldEffect() != null && !event.isOverride()) return;
        Player attacker = resolveFreezer(event);
        if (attacker != null && !attacker.equals(victim)) {
            freezers.put(victim.getUniqueId(), attacker.getUniqueId());
            tag(attacker, victim);
        } else if (event.getOldEffect() == null) {
            freezers.remove(victim.getUniqueId());
        }
    }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFreezeDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FREEZE) return;
        if (!(event.getEntity() instanceof Player victim)) return;
        UUID freezer = freezers.get(victim.getUniqueId());
        if (freezer == null || !victim.hasPotionEffect(PotionEffectType.FREEZING)) return;
        Player attacker = Bukkit.getPlayer(freezer);
        if (attacker != null) tag(attacker, victim);
    }
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        freezers.remove(event.getPlayer().getUniqueId());
    }
    private void tag(Player attacker, Player victim) {
        // Same player
        if (attacker.equals(victim)) return;
        // Creative check
        if (!config.isApplyInCreative()) {
            if (attacker.getGameMode() == GameMode.CREATIVE || victim.getGameMode() == GameMode.CREATIVE) return;
        }
        // World check
        String world = victim.getWorld().getName();
        if (config.getIgnoreWorlds().contains(world)) return;
        manager.tagFromPvP(attacker, victim);
    }
    private Player resolveAttacker(EntityDamageByEntityEvent event) {
        // Direct melee.
        if (event.getDamager() instanceof Player p) {
            return p;
        }
        // Projectiles (arrows, tridents, snowballs, ender pearls, thrown splash/lingering
        // damage potions, fishing hook, etc. — all extend Projectile). The shooter is the
        // real attacker.
        if (config.isApplyToProjectiles() && event.getDamager() instanceof Projectile projectile) {
            if (projectile.getShooter() instanceof Player shooter) {
                return shooter;
            }
        }
        // Tamed pets (wolf, cat, etc.). The damager is the animal; credit its owner so
        // "sic your wolf on them and log out" is not a free bypass.
        if (config.isApplyToPets() && event.getDamager() instanceof Tameable tameable && tameable.isTamed()) {
            AnimalTamer owner = tameable.getOwner();
            if (owner instanceof Player ownerPlayer) {
                return ownerPlayer;
            }
        }
        return null;
    }
    private Player resolveFreezer(EntityPotionEffectEvent event) {
        if (!config.isApplyToProjectiles()) return null;
        return switch (event.getCause()) {
            case POTION_SPLASH, ARROW -> event.getSource() instanceof Player p ? p : null;
            case AREA_EFFECT_CLOUD -> event.getSource() instanceof AreaEffectCloud cloud
                    && cloud.getSource() instanceof Player p ? p : null;
            default -> null;
        };
    }
}
