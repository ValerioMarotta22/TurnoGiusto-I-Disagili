package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.RichiestaAssenza;
import it.disagili.turnogiusto.model.TipoAssenza;
import it.disagili.turnogiusto.model.StatoRichiestaAssenza;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.control.*;
import java.time.format.DateTimeFormatter;
import java.util.function.Function;

/** Presentazione condivisa dell'elenco dipendente e dell'elenco titolare. Nessuna regola di business. */
final class TabellaRichiesteAssenza {
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter ORARIO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private TabellaRichiesteAssenza() { }

    static void configura(TableView<RichiestaAssenza> tabella, boolean mostraDipendente) {
        colonna(tabella, "ID", r -> String.valueOf(r.id()), 55);
        if (mostraDipendente) colonna(tabella, "Dipendente", RichiestaAssenza::nomeDipendente, 140);
        colonna(tabella, "Tipo", r -> r.tipo() == TipoAssenza.FERIE ? "Ferie" : "Permesso", 90);
        colonna(tabella, "Dal", r -> r.inizio().format(r.tipo() == TipoAssenza.FERIE ? DATA : ORARIO), 135);
        // Per le ferie la UI mostra l'ultimo giorno incluso, mentre nel database la fine e esclusa.
        colonna(tabella, "Al", r -> r.tipo() == TipoAssenza.FERIE
                ? r.fine().minusDays(1).format(DATA) : r.fine().format(ORARIO), 135);
        colonna(tabella, "Motivo", RichiestaAssenza::motivo, 160);
        if (mostraDipendente) {
            colonna(tabella, "Stato", r -> r.stato().toString(), 100);
        } else {
            TableColumn<RichiestaAssenza, StatoRichiestaAssenza> stato = new TableColumn<>("Stato");
            stato.setId("statoRichiestaColonna");
            stato.setPrefWidth(110);
            stato.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().stato()));
            stato.setCellFactory(c -> new CellaStatoRichiesta());
            tabella.getColumns().add(stato);
        }
        colonna(tabella, "Nota del titolare", RichiestaAssenza::notaValutazione, 180);
        tabella.setPlaceholder(new Label("Nessuna richiesta da mostrare."));
        tabella.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
    }

    private static void colonna(TableView<RichiestaAssenza> tabella, String titolo,
                                 Function<RichiestaAssenza, String> testo, int larghezza) {
        TableColumn<RichiestaAssenza, String> colonna = new TableColumn<>(titolo);
        colonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(testo.apply(c.getValue())));
        colonna.setPrefWidth(larghezza);
        tabella.getColumns().add(colonna);
    }
}
