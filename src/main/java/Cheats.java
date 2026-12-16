import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.math.GridPoint2;

import java.util.ArrayList;
import java.util.EnumSet;

/**
 * Cheat codes, typed into the HUD console (opened with the backtick key), as in Rebound. Toggle
 * cheats stay on until typed again, for as long as this game lasts.
 *
 * In co-op the host runs the robots, the bosses and the gates, so what changes those happens on
 * the host. A joining player's world cheats (clear, killboss, gates, boss N, win) are sent to the
 * host and done there. Their own toggles work on their own computer, and the two that the host's
 * robots have to know about (invis, dmg) ride along in the position updates (PlayerState). Paths
 * are worked out on the host, so only the host or a solo player can see them.
 */
public class Cheats {
    public enum Cheat {
        GOD("god", "max health, take no damage"),
        INVISIBLE("invis", "robots and bosses can't see you"),
        SPEED("speed", "move twice as fast"),
        NO_COOLDOWN("spam", "no wait in-between attacks"),
        ONE_HIT("dmg", "attacks destroy a robot or a boss in one hit"),
        NOCLIP("noclip", "walk through walls, props and gates"),
        PATHS("paths", "show each robot's and boss's planned route and the tile costs");

        public final String command;
        public final String help;

        Cheat(String command, String help) {
            this.command = command;
            this.help = help;
        }
    }

    private static final int BOSS_MIN_TILES = 3; // boss N lands this many tiles or more from the boss,
    private static final int BOSS_MAX_TILES = 7; // and no more than this
    private static final String SENT = "sent to the host";
    // where a spawned weapon lands, in map pixels from the hero's feet: the first free spot is used
    private static final float[][] SPAWN_SPOTS = {
            {0, -18}, {0, 18}, {52, 0}, {-52, 0}, {0, -46}, {0, 46}, {52, -32}, {-52, -32}, {52, 32}, {-52, 32}};
    private static final float SPAWN_CLEARANCE = 8f; // free floor a spawned weapon needs around its middle
    private static final float SPAWN_SPACING = 24f; // and how far it stays from weapons already there

    private final HUD hud;
    private final GameWorld world;
    private final TileMap tileMap;
    private final Hero player;
    private final Networking networking;
    private final EnumSet<Cheat> active = EnumSet.noneOf(Cheat.class);

    public Cheats(HUD hud, GameWorld world, TileMap tileMap, Hero player, Networking networking) {
        this.hud = hud;
        this.world = world;
        this.tileMap = tileMap;
        this.player = player;
        this.networking = networking;
        for (Cheat cheat : Cheat.values()) {
            hud.registerAction(cheat.command, new HUDActionCommand() {
                public String execute(String[] cmd) {
                    if (!active.remove(cheat)) active.add(cheat);
                    apply(cheat, isOn(cheat));
                    String result = cheat.command + (isOn(cheat) ? " on" : " off");
                    if (cheat == Cheat.PATHS && isOn(cheat) && isJoiner()) result += " (robots' routes are only known on the host)";
                    return result;
                }

                public String help(String[] cmd) {
                    return cheat.help + " (toggle)";
                }
            });
        }
        hud.registerAction("clear", new HUDActionCommand() {
            public String execute(String[] cmd) {
                return isJoiner() ? send(cmd) : clearRobots();
            }

            public String help(String[] cmd) {
                return "destroy every robot";
            }
        });
        hud.registerAction("killboss", new HUDActionCommand() {
            public String execute(String[] cmd) {
                return isJoiner() ? send(cmd) : killBoss();
            }

            public String help(String[] cmd) {
                return "destroy the boss you are fighting (or the next one); it drops its key";
            }
        });
        hud.registerAction("gates", new HUDActionCommand() {
            public String execute(String[] cmd) {
                return isJoiner() ? send(cmd) : openGates(tileMap.getGates().size());
            }

            public String help(String[] cmd) {
                return "open every gate";
            }
        });
        hud.registerAction("boss", new HUDActionCommand() {
            public String execute(String[] cmd) {
                int stage = stageNumber(cmd, 1);
                if (stage < 1 || stage > bossCount()) return "usage: boss <1-" + bossCount() + ">";
                String opened = isJoiner() ? send(cmd) : openGates(stage - 1);
                return teleportToBoss(stage) + "; " + opened;
            }

            public String help(String[] cmd) {
                return "skip to boss <1-" + bossCount() + ">: open the gates before it and go to its arena";
            }
        });
        hud.registerAction("gate", new HUDActionCommand() {
            public String execute(String[] cmd) {
                int number = stageNumber(cmd, 1);
                int gateCount = tileMap.getGates().size();
                return number < 1 || number > gateCount ? "usage: gate <1-" + gateCount + ">" : teleportToGate(number);
            }

            public String help(String[] cmd) {
                return "go to gate <1-" + tileMap.getGates().size() + ">, without opening it";
            }
        });
        hud.registerAction("win", new HUDActionCommand() {
            public String execute(String[] cmd) {
                if (tileMap.getExit() == null) return "this map has no exit";
                String cleared = isJoiner() ? send(cmd) : clearDungeon();
                return teleportToExit() + "; " + cleared;
            }

            public String help(String[] cmd) {
                return "destroy every boss, open every gate and go to the exit";
            }
        });
        registerWeapons("sword", WeaponType.MELEE);
        registerWeapons("staff", WeaponType.MAGIC);
        registerWeapons("bow", WeaponType.RANGED);
        hud.registerAction("fullscreen", new HUDActionCommand() {
            public String execute(String[] cmd) {
                Main.toggleFullscreen();
                return Gdx.graphics.isFullscreen() ? "fullscreen on" : "fullscreen off";
            }

            public String help(String[] cmd) {
                return "switch between the window and fullscreen (same as F11)";
            }
        });
        hud.registerAction("give", new HUDActionCommand() {
            public String execute(String[] cmd) {
                for (Powerup powerup : Powerup.values()) {
                    if (cmd.length > 1 && powerup.name().equalsIgnoreCase(cmd[1])) {
                        player.applyPowerup(powerup);
                        return powerup.displayName + " given";
                    }
                }
                StringBuilder names = new StringBuilder();
                for (Powerup powerup : Powerup.values()) names.append(names.length() == 0 ? "" : ", ").append(powerup.name().toLowerCase());
                return "usage: give <" + names + ">";
            }

            public String help(String[] cmd) {
                return "put a powerup on yourself";
            }
        });
        hud.registerView("Toggles", new HUDViewCommand(HUDViewCommand.Visibility.WHEN_OPEN) {
            public String execute(boolean consoleIsOpen) {
                return names(EnumSet.allOf(Cheat.class));
            }
        });
        hud.registerView("Actions", new HUDViewCommand(HUDViewCommand.Visibility.WHEN_OPEN) {
            public String execute(boolean consoleIsOpen) {
                return "clear, killboss, gates, win\nboss <1-" + bossCount() + ">, gate <1-" + tileMap.getGates().size() + ">\nsword|staff|bow <1-3>\nfullscreen";
            }
        });
        hud.registerView("On", new HUDViewCommand(HUDViewCommand.Visibility.WHEN_OPEN) {
            public String execute(boolean consoleIsOpen) {
                return active.isEmpty() ? "none" : names(active);
            }
        });
    }

    private boolean isJoiner() {
        return Networking.isClient(networking.getLocalPlayerId());
    }

    private String send(String[] cmd) {
        networking.sendCheat(String.join(" ", cmd).toLowerCase());
        return SENT;
    }

    private void apply(Cheat cheat, boolean on) {
        switch (cheat) {
            case GOD:
                player.setInvulnerable(on);
                break;
            case INVISIBLE:
                player.setHidden(on);
                break;
            case SPEED:
                player.setFast(on);
                break;
            case NO_COOLDOWN:
                player.setNoCooldown(on);
                break;
            case ONE_HIT:
                player.setOneHitKills(on);
                break;
            case NOCLIP:
                player.setNoclip(on);
                break;
            default:
                break;
        }
    }

    public boolean isOn(Cheat cheat) {
        return active.contains(cheat);
    }

    /**
     * Call once a frame. On the host, carries out the world cheats the joining player typed.
     */
    public void update() {
        if (networking.getLocalPlayerId() != Networking.HOST_PLAYER_ID) return;
        for (int id = Networking.HOST_PLAYER_ID + 1; id <= Networking.MAX_PLAYERS; id++) {
            String line;
            while ((line = networking.pollCheat(id)) != null) {
                hud.print("P" + id + ": " + line + " - " + runForJoiner(line.split(" ")));
            }
        }
    }

    private String runForJoiner(String[] cmd) {
        switch (cmd[0]) {
            case "clear":
                return clearRobots();
            case "killboss":
                return killBoss();
            case "gates":
                return openGates(tileMap.getGates().size());
            case "win":
                return clearDungeon();
            case "boss":
                int stage = stageNumber(cmd, 1);
                return stage < 1 ? "no such boss" : openGates(stage - 1);
            default:
                return "not a world cheat";
        }
    }

    /** Draws what the paths cheat shows over the map. Call with the map's projection, after the map. */
    public void drawWorld(SpriteBatch batch) {
        // the view is never further than its own size from the hero, even where it stops at the map's edge
        if (isOn(Cheat.PATHS)) world.drawPaths(batch, hud.art, player.getX(), player.getY(), hud.getViewWidth(), hud.getViewHeight());
    }

    private String clearRobots() {
        int destroyed = world.destroyAllEnemies();
        return destroyed + " robot" + (destroyed == 1 ? "" : "s") + " destroyed";
    }

    private String killBoss() {
        Boss boss = world.getBosses().nextBoss();
        if (boss == null) return "no bosses left";
        world.getBosses().defeat(boss);
        return "boss " + (boss.id + 1) + " destroyed; its key is on the floor";
    }

    /** Opens the first `count` gates, the ones the party would have reached by then. */
    private String openGates(int count) {
        ArrayList<GridPoint2> gates = tileMap.getGates();
        int opened = 0;
        for (int i = 0; i < count && i < gates.size(); i++) {
            if (tileMap.isGateUnlocked(gates.get(i))) continue;
            tileMap.openGate(gates.get(i));
            opened++;
        }
        return opened == 0 ? "no gates to open" : opened + " gate" + (opened == 1 ? "" : "s") + " opened";
    }

    private int bossCount() {
        return tileMap.getBossSpawns().size();
    }

    /** The number typed as word `index`, or -1 if it is missing or not a number. */
    private static int stageNumber(String[] cmd, int index) {
        try {
            return Integer.parseInt(cmd[index]);
        } catch (ArrayIndexOutOfBoundsException | NumberFormatException e) {
            return -1;
        }
    }

    /** What the exit waits for: every boss destroyed and every gate open. */
    private String clearDungeon() {
        BossRoster roster = world.getBosses();
        for (int i = 0; i < bossCount(); i++) {
            Boss boss = roster.getBoss(i);
            if (boss != null) roster.defeat(boss);
        }
        openGates(tileMap.getGates().size());
        return "the dungeon is cleared";
    }

    /** Goes to boss `stage` (1 is the first). */
    private String teleportToBoss(int stage) {
        BossRoster roster = world.getBosses();
        Boss boss = roster.getBoss(stage - 1);
        // a boss that is gone has left its arena empty: go to where it stood
        GridPoint2 spawn = roster.getSpawn(stage - 1);
        float targetX = boss != null ? boss.getX() : (spawn.x + 0.5f) * TileMap.TILE_SIZE;
        float targetY = boss != null ? boss.getY() : (spawn.y + 0.5f) * TileMap.TILE_SIZE;
        return placeNear(targetX, targetY) ? "teleported to boss " + stage : "no room near boss " + stage;
    }

    /** Goes to the floor in front of gate `number` (1 is the first). */
    private String teleportToGate(int number) {
        GridPoint2 gate = tileMap.getGates().get(number - 1);
        boolean moved = player.teleport((gate.x + 1) * TileMap.TILE_SIZE, gate.y - 1);
        return moved ? "teleported to gate " + number : "the floor in front of gate " + number + " is blocked";
    }

    /** Adds the cheat that spawns weapons of one kind: its name, then the tier (1-3). */
    private void registerWeapons(String command, WeaponType type) {
        hud.registerAction(command, new HUDActionCommand() {
            public String execute(String[] cmd) {
                int tier = stageNumber(cmd, 1);
                for (Weapon weapon : Weapon.values()) {
                    if (weapon.type == type && weapon.tier == tier) return spawnWeapon(weapon);
                }
                return "usage: " + command + " <1-3>";
            }

            public String help(String[] cmd) {
                StringBuilder names = new StringBuilder();
                for (Weapon weapon : Weapon.values()) {
                    if (weapon.type == type) names.append(names.length() == 0 ? "" : ", ").append(weapon.tier).append(" ").append(weapon.displayName);
                }
                return "put " + command + " <1-3> on the floor by you: " + names;
            }
        });
    }

    private String spawnWeapon(Weapon weapon) {
        float x = player.getX();
        float y = player.getY();
        for (float[] spot : SPAWN_SPOTS) {
            float spotX = player.getX() + spot[0];
            float spotY = player.getY() + spot[1];
            if (tileMap.overlapsSolid(spotX, spotY, SPAWN_CLEARANCE, SPAWN_CLEARANCE)
                    || world.hasWeaponNear(spotX, spotY, SPAWN_SPACING)
                    || !tileMap.hasClearLine(player.getX(), player.getY(), spotX, spotY)) continue;
            x = spotX;
            y = spotY;
            break;
        }
        world.dropWeapon(weapon, x, y, 0f);
        return weapon.displayName + " on the floor (E: pick up)";
    }

    private String teleportToExit() {
        GridPoint2 exit = tileMap.getExit();
        boolean moved = player.teleport((exit.x + 1) * TileMap.TILE_SIZE, exit.y - 1);
        return moved ? "teleported to the exit" : "the floor in front of the exit is blocked";
    }

    /**
     * Puts the hero on open floor a few tiles from (x, y), with nothing in the way between them,
     * trying the nearest tiles first. Returns false if there is no such spot.
     */
    private boolean placeNear(float x, float y) {
        int centerCol = (int) Math.floor(x / TileMap.TILE_SIZE);
        int centerRow = TileMap.rowAt(y);
        for (int ring = BOSS_MIN_TILES; ring <= BOSS_MAX_TILES; ring++) {
            // below the target first: the way a party comes in
            for (int rowStep = -ring; rowStep <= ring; rowStep++) {
                for (int colStep = -ring; colStep <= ring; colStep++) {
                    if (Math.max(Math.abs(colStep), Math.abs(rowStep)) != ring) continue;
                    int col = centerCol + colStep;
                    int row = centerRow + rowStep;
                    if (tileMap.isSolid(col, row)) continue;
                    float spotX = (col + 0.5f) * TileMap.TILE_SIZE;
                    if (!tileMap.hasClearLine(spotX, (row + 0.5f) * TileMap.TILE_SIZE, x, y)) continue;
                    if (player.teleport(spotX, row)) return true;
                }
            }
        }
        return false;
    }

    private static String names(EnumSet<Cheat> cheats) {
        StringBuilder names = new StringBuilder();
        for (Cheat cheat : cheats) {
            if (names.length() > 0) names.append(", ");
            names.append(cheat.command);
        }
        return names.toString();
    }
}
