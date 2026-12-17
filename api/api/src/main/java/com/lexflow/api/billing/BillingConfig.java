package com.lexflow.api.billing;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import lombok.Getter;
import lombok.Setter;

@Component
@ConfigurationProperties("fuero.billing")
@Getter @Setter
public class BillingConfig {
    private boolean enabled;
    private boolean live;
    private String key = "", webhook = "", solo = "", despacho = "", extra = "", origin = "";

    boolean ready() {
        String mode = live ? "live" : "test";
        return enabled && key.matches("(sk|rk)_" + mode + "_.+") && webhook.startsWith("whsec_")
                && solo.startsWith("price_") && despacho.startsWith("price_") && extra.startsWith("price_")
                && !solo.equals(despacho) && !solo.equals(extra) && !despacho.equals(extra)
                && (origin.matches("https://[a-zA-Z0-9.-]+(:[0-9]+)?")
                    || (!live && origin.matches("http://(localhost|127\\.0\\.0\\.1)(:[0-9]+)?")));
    }
}
