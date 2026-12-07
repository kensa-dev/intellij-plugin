package sample;

import dev.kensa.Action;
import dev.kensa.GivensContext;

class CardCheckoutTest extends BaseCheckoutTest {

    @Override
    protected Action<GivensContext> aPaymentMethod() {
        return context -> method = "card";
    }
}
