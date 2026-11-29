package lib.kasuga.create.content.train.drive;

import java.util.Objects;

/** Signed notch: positive = power, zero = coast, negative = service brake. */
public record CabCommand(Reverser reverser, int notch, int powerNotches, int brakeNotches) {
    public enum Reverser { FORWARD, NEUTRAL, REVERSE }

    public CabCommand {
        Objects.requireNonNull(reverser);
        if (powerNotches < 1 || brakeNotches < 1 || notch > powerNotches || notch < -brakeNotches) {
            throw new IllegalArgumentException("Notch outside the cab's configured range");
        }
    }

    public double traction() {
        return reverser == Reverser.NEUTRAL ? 0 : Math.max(notch, 0) / (double) powerNotches;
    }

    public double brake() {
        return -Math.min(notch, 0) / (double) brakeNotches;
    }

    public double signedTraction() {
        return reverser == Reverser.REVERSE ? -traction() : traction();
    }
}
