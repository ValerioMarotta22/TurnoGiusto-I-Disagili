package it.disagili.turnogiusto.support;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/** Data stabile per gli scenari delle richieste: non diventano passati col trascorrere del tempo. */
public final class OrologioTest {
    public static final Clock DICEMBRE_2026 = Clock.fixed(
            Instant.parse("2026-12-04T10:00:00Z"), ZoneId.of("Europe/Rome"));
    private OrologioTest() { }
}
