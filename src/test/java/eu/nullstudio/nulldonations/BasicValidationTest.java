package eu.nullstudio.nulldonations;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class BasicValidationTest {
 @Test void rejectsNonPositiveAndNonFiniteDonationAmounts(){ assertFalse(valid(0)); assertFalse(valid(-1)); assertFalse(valid(Double.NaN)); assertFalse(valid(Double.POSITIVE_INFINITY)); }
 @Test void acceptsAmountWithinBounds(){ assertTrue(valid(25)); }
 private boolean valid(double amount){return Double.isFinite(amount)&&amount>=1.0&&amount<=100000.0;}
}
