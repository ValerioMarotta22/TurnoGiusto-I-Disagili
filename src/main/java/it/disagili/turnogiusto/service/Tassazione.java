package it.disagili.turnogiusto.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Stima delle trattenute su un lordo mensile, con le regole 2026:
 * contributi INPS 9,19%, IRPEF a scaglioni 23/33/43% sul reddito annuo stimato (mese x 12),
 * detrazioni da lavoro dipendente e sostegni ai redditi bassi.
 * Non comprende addizionali regionali e comunali, carichi di famiglia, TFR e mensilità aggiuntive:
 * la busta paga ufficiale resta del consulente del lavoro.
 */
public final class Tassazione {

    private static final BigDecimal ALIQUOTA_INPS = new BigDecimal("0.0919");

    private Tassazione() { }

    /** Il netto è lordo - INPS - IRPEF + bonus. */
    public record Trattenute(BigDecimal inps, BigDecimal irpef, BigDecimal bonus, BigDecimal netto) { }

    public static Trattenute mensili(BigDecimal lordo) {
        var inps = lordo.multiply(ALIQUOTA_INPS).setScale(2, RoundingMode.HALF_UP);
        double reddito = lordo.subtract(inps).doubleValue() * 12;

        double lorda = 0.23 * Math.min(reddito, 28_000)
                + 0.33 * Math.clamp(reddito - 28_000, 0, 22_000)
                + 0.43 * Math.max(0, reddito - 50_000);

        double detrazione = reddito <= 15_000 ? 1_955
                : reddito <= 28_000 ? 1_910 + 1_190 * (28_000 - reddito) / 13_000
                : reddito <= 50_000 ? 1_910 * (50_000 - reddito) / 22_000 : 0;
        if (reddito > 25_000 && reddito <= 35_000) detrazione += 65;

        double ulteriore = reddito <= 20_000 || reddito > 40_000 ? 0
                : reddito <= 32_000 ? 1_000 : 1_000 * (40_000 - reddito) / 8_000;

        double somma = reddito > 20_000 ? 0
                : reddito * (reddito <= 8_500 ? 0.071 : reddito <= 15_000 ? 0.053 : 0.048);
        double integrativo = reddito <= 15_000 && lorda > detrazione - 75 ? 1_200 : 0;

        var irpef = mensile(Math.max(0, lorda - detrazione - ulteriore));
        var bonus = mensile(somma + integrativo);
        return new Trattenute(inps, irpef, bonus, lordo.subtract(inps).subtract(irpef).add(bonus));
    }

    private static BigDecimal mensile(double annuo) {
        return BigDecimal.valueOf(annuo / 12).setScale(2, RoundingMode.HALF_UP);
    }
}
