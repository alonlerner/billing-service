package com.alonlerner.billing.billing.adapter.in.web;

import com.alonlerner.billing.shared.Money;

/** Money in requests and responses. The amount is a decimal string, so clients never read it as a float. */
record MoneyJson(String amount, String currency) {

    static MoneyJson from(Money money) {
        return new MoneyJson(money.amount().toPlainString(), money.currency().getCurrencyCode());
    }

    Money toMoney() {
        return Money.of(amount, currency);
    }
}
