package cn.kycraft.lattice.create.content.train.drive;

import java.util.Objects;

/**
 * Independent normalized execution channels. The legacy notch constructor is input conversion only.
 */
public record CabCommand(Reverser reverser, double traction, double brakeI, double brakeD) {
    public enum Reverser {
        FORWARD,
        NEUTRAL,
        REVERSE
    }

    public CabCommand {
        Objects.requireNonNull(reverser);
        if (!Double.isFinite(traction)
                || !Double.isFinite(brakeI)
                || !Double.isFinite(brakeD)
                || traction < 0
                || traction > 1
                || brakeI < 0
                || brakeI > 1
                || brakeD < 0
                || brakeD > 1) throw new IllegalArgumentException("Execution demand outside 0..1");
        if (reverser == Reverser.NEUTRAL) traction = 0;
    }

    public CabCommand(Reverser reverser, int notch, int powerNotches, int brakeNotches) {
        this(
                reverser,
                power(notch, powerNotches, brakeNotches),
                0,
                braking(notch, powerNotches, brakeNotches));
    }

    private static double power(int notch, int power, int brake) {
        if (power < 1 || brake < 1 || notch > power || notch < -brake)
            throw new IllegalArgumentException("Notch range");
        return Math.max(0, notch) / (double) power;
    }

    private static double braking(int notch, int power, int brake) {
        power(notch, power, brake);
        return -Math.min(0, notch) / (double) brake;
    }

    /** Final mapping for backends exposing one brake channel. */
    public double brake() {
        return Math.max(brakeI, brakeD);
    }

    public double signedTraction() {
        return reverser == Reverser.REVERSE ? -traction : traction;
    }
}
