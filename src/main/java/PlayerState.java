public class PlayerState {
    public int id;
    public float x;
    public float y;
    public String facing = "s";
    public boolean moving;
    public float walkTime;
    public HeroClass heroClass = HeroClass.KNIGHT;
    public Weapon weapon = Weapon.IRON_SWORD;
    public OffHand offHand = OffHand.KITE_SHIELD;
    public Float aimAngle;
    public boolean charging;
    public float chargeTime;
    public boolean blocking;
    public float health = Hero.MAX_HEALTH;
    public AttackEvent attack;
}

