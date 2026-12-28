package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.ConsuntivoDipendente;
import it.disagili.turnogiusto.service.ResocontoConsulente;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;

import java.util.List;
import java.util.function.Function;

/** Parti comuni alle schermate delle ore (US21) e del riepilogo mensile (US18). */
final class TabellaConsuntivo {

    private TabellaConsuntivo() { }

    static void colonna(TableColumn<ConsuntivoDipendente, String> colonna,
                        Function<ConsuntivoDipendente, String> testo) {
        colonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(testo.apply(c.getValue())));
    }

    static String ore(long minuti) {
        return ResocontoConsulente.ore(minuti) + " h";
    }

    static void esito(Label messaggio, String testo, boolean errore) {
        messaggio.setText(testo);
        messaggio.getStyleClass().remove("errore");
        if (errore) messaggio.getStyleClass().add("errore");
    }

    /** Segnala ciò che resta fuori dalla paga: turni senza contratto e assenze oltre il maturato. */
    static String avvisoContratti(List<ConsuntivoDipendente> righe) {
        var nomi = righe.stream().filter(r -> r.turniSenzaContratto() > 0)
                .map(ConsuntivoDipendente::nomeCompleto).toList();
        var oltre = righe.stream().filter(r -> r.ferie().minutiNonCoperti() > 0)
                .map(r -> r.nomeCompleto() + " (" + ore(r.ferie().minutiNonCoperti()) + ")").toList();
        String testo = nomi.isEmpty() ? "" : "Attenzione: turni senza un contratto valido, non retribuiti nel calcolo, per "
                + String.join(", ", nomi) + ". ";
        if (!oltre.isEmpty()) testo += "Ferie o permessi oltre il maturato, non pagati: " + String.join(", ", oltre) + ".";
        return testo.strip();
    }
}
