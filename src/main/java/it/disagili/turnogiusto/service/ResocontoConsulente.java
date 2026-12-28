package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.ConsuntivoDipendente;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * US19 - resoconto per il consulente del lavoro, in un file Excel (.xlsx) con due fogli:
 * "Riepilogo" (quanto spetta a ciascuno) e "Dettaglio" (come si arriva a quelle cifre).
 * I numeri sono celle numeriche: si leggono bene con Excel in qualsiasi lingua.
 * Un .xlsx è uno zip di file XML: si scrive senza librerie aggiuntive.
 */
public final class ResocontoConsulente {

    // Stili, nell'ordine in cui sono definiti in STILI.
    private static final int TITOLO = 1, INTESTAZIONE = 2, TESTO = 3, ORE = 4, EURO = 5,
            TESTO_TOTALE = 6, ORE_TOTALE = 7, EURO_TOTALE = 8, NOTA = 9;

    private ResocontoConsulente() { }

    /** Una colonna: titolo, larghezza, stile e valore (testo o numero). */
    private record Colonna(String titolo, int larghezza, int stile,
                           Function<ConsuntivoDipendente, Object> valore) { }

    private static final List<Colonna> RIEPILOGO = List.of(
            testo("Dipendente", 24, ConsuntivoDipendente::nomeCompleto),
            testo("Ruolo", 14, r -> r.ruolo().toString()),
            ore("Ore lavorate", r -> r.minuti()),
            ore("di cui straordinarie", r -> r.minutiStraordinario()),
            ore("Ore di ferie pagate", r -> r.ferie().minutiFerie()),
            ore("Ore di permesso pagate", r -> r.ferie().minutiPermesso()),
            euro("Lordo", ConsuntivoDipendente::retribuzione),
            euro("Trattenute (INPS + IRPEF)", r -> trattenute(r).inps().add(trattenute(r).irpef())),
            euro("Bonus", r -> trattenute(r).bonus()),
            euro("Netto stimato", r -> trattenute(r).netto()));

    private static final List<Colonna> DETTAGLIO = List.of(
            testo("Dipendente", 24, ConsuntivoDipendente::nomeCompleto),
            ore("Ore ordinarie", r -> r.minutiOrdinari()),
            ore("Ore straordinarie", r -> r.minutiStraordinario()),
            ore("Ore oltre il maturato (non pagate)", r -> r.ferie().minutiNonCoperti()),
            euro("Paga ordinaria", ConsuntivoDipendente::retribuzioneOrdinaria),
            euro("Paga straordinari", ConsuntivoDipendente::retribuzioneStraordinario),
            euro("Paga ferie e permessi", r -> r.ferie().paga()),
            euro("Contributi INPS", r -> trattenute(r).inps()),
            euro("IRPEF stimata", r -> trattenute(r).irpef()),
            ore("Saldo ferie (ore)", r -> r.ferie().saldoFerie()),
            ore("Saldo permessi (ore)", r -> r.ferie().saldoPermessi()));

    private static final List<String> NOTE = List.of(
            "Le ore sono in decimali: 7,50 significa 7 ore e mezza.",
            "Straordinario: +30%, +60% dalle 24 alle 6. Ferie e permessi sono pagati fino al maturato.",
            "Netto indicativo: senza addizionali locali, carichi di famiglia, TFR e mensilità aggiuntive.");

    public static byte[] excel(YearMonth mese, List<ConsuntivoDipendente> righe, boolean definitivo) {
        String titolo = "TurnoGiusto - Retribuzioni di "
                + mese.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ITALIAN))
                + (definitivo ? " (definitivo)" : " (provvisorio: mese non concluso)");
        var uscita = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(uscita, StandardCharsets.UTF_8)) {
            voce(zip, "[Content_Types].xml", TIPI);
            voce(zip, "_rels/.rels", RELAZIONI);
            voce(zip, "xl/workbook.xml", LIBRO);
            voce(zip, "xl/_rels/workbook.xml.rels", RELAZIONI_LIBRO);
            voce(zip, "xl/styles.xml", STILI);
            voce(zip, "xl/worksheets/sheet1.xml", foglio(titolo, RIEPILOGO, righe, NOTE));
            voce(zip, "xl/worksheets/sheet2.xml", foglio(titolo, DETTAGLIO, righe, List.of()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return uscita.toByteArray();
    }

    public static void salva(Path file, byte[] excel) throws IOException {
        Files.write(file, excel);
    }

    /** Ore in decimali: 7 ore e mezza sono 7,50. */
    public static String ore(long minuti) {
        return importo(decimali(minuti));
    }

    public static String importo(BigDecimal valore) {
        return valore.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    private static BigDecimal decimali(long minuti) {
        return BigDecimal.valueOf(minuti).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
    }

    private static Tassazione.Trattenute trattenute(ConsuntivoDipendente r) {
        return Tassazione.mensili(r.retribuzione());
    }

    private static Colonna testo(String titolo, int larghezza, Function<ConsuntivoDipendente, Object> valore) {
        return new Colonna(titolo, larghezza, TESTO, valore);
    }

    private static Colonna ore(String titolo, Function<ConsuntivoDipendente, Long> minuti) {
        return new Colonna(titolo, 15, ORE, r -> decimali(minuti.apply(r)));
    }

    private static Colonna euro(String titolo, Function<ConsuntivoDipendente, BigDecimal> valore) {
        return new Colonna(titolo, 16, EURO, valore::apply);
    }

    /** Titolo, intestazioni (bloccate durante lo scorrimento), una riga a persona, totali e note. */
    private static String foglio(String titolo, List<Colonna> colonne, List<ConsuntivoDipendente> righe,
                                 List<String> note) {
        var xml = new StringBuilder("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<sheetPr><pageSetUpPr fitToPage=\"1\"/></sheetPr>"
                + "<sheetViews><sheetView workbookViewId=\"0\">"
                + "<pane xSplit=\"1\" ySplit=\"3\" topLeftCell=\"B4\" state=\"frozen\"/></sheetView></sheetViews>"
                + "<sheetFormatPr defaultRowHeight=\"15\"/><cols>");
        for (int i = 0; i < colonne.size(); i++) {
            xml.append("<col min=\"").append(i + 1).append("\" max=\"").append(i + 1)
                    .append("\" width=\"").append(colonne.get(i).larghezza()).append("\" customWidth=\"1\"/>");
        }
        xml.append("</cols><sheetData>");
        int n = 1;
        riga(xml, n, List.of(titolo), List.of(TITOLO));
        n = 3;
        riga(xml, n, colonne.stream().map(c -> (Object) c.titolo()).toList(),
                colonne.stream().map(c -> INTESTAZIONE).toList());
        for (var r : righe) {
            riga(xml, ++n, colonne.stream().map(c -> c.valore().apply(r)).toList(),
                    colonne.stream().map(Colonna::stile).toList());
        }
        var totali = new ArrayList<Object>();
        var stili = new ArrayList<Integer>();
        for (var c : colonne) {
            if (c.stile() == TESTO) {
                totali.add(totali.isEmpty() ? "Totale" : "");
                stili.add(TESTO_TOTALE);
            } else {
                totali.add(righe.stream().map(r -> (BigDecimal) c.valore().apply(r))
                        .reduce(BigDecimal.ZERO, BigDecimal::add));
                stili.add(c.stile() == ORE ? ORE_TOTALE : EURO_TOTALE);
            }
        }
        riga(xml, ++n, totali, stili);
        n++;
        for (var testo : note) riga(xml, ++n, List.of(testo), List.of(NOTA));
        return xml.append("</sheetData><pageMargins left=\"0.4\" right=\"0.4\" top=\"0.5\" bottom=\"0.5\" "
                + "header=\"0.3\" footer=\"0.3\"/><pageSetup paperSize=\"9\" orientation=\"landscape\" "
                + "fitToHeight=\"0\"/></worksheet>").toString();
    }

    /** I testi sono scritti come stringhe: Excel non li esegue mai come formule. */
    private static void riga(StringBuilder xml, int numero, List<Object> valori, List<Integer> stili) {
        xml.append("<row r=\"").append(numero).append('"');
        // Le intestazioni lunghe vanno a capo: serve spazio per tre righe.
        if (stili.getFirst() == INTESTAZIONE) xml.append(" ht=\"48\" customHeight=\"1\"");
        xml.append('>');
        for (int i = 0; i < valori.size(); i++) {
            xml.append("<c r=\"").append((char) ('A' + i)).append(numero).append("\" s=\"").append(stili.get(i));
            if (valori.get(i) instanceof BigDecimal numeroCella) {
                xml.append("\"><v>").append(numeroCella.toPlainString()).append("</v></c>");
            } else {
                xml.append("\" t=\"inlineStr\"><is><t>").append(sicuro(valori.get(i).toString()))
                        .append("</t></is></c>");
            }
        }
        xml.append("</row>");
    }

    private static String sicuro(String testo) {
        return testo.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "")
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static void voce(ZipOutputStream zip, String nome, String xml) throws IOException {
        zip.putNextEntry(new ZipEntry(nome));
        zip.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" + xml)
                .getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static final String TIPI = """
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
            <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
            <Default Extension="xml" ContentType="application/xml"/>
            <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
            <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
            <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
            <Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
            </Types>""";

    private static final String RELAZIONI = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
            <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
            </Relationships>""";

    private static final String LIBRO = """
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
            <sheets><sheet name="Riepilogo" sheetId="1" r:id="rId1"/><sheet name="Dettaglio" sheetId="2" r:id="rId2"/></sheets>
            </workbook>""";

    private static final String RELAZIONI_LIBRO = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
            <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
            <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
            <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
            </Relationships>""";

    private static final String STILI = """
            <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
            <numFmts count="2"><numFmt numFmtId="164" formatCode="#,##0.00"/><numFmt numFmtId="165" formatCode="#,##0.00\\ &quot;€&quot;"/></numFmts>
            <fonts count="5">
            <font><sz val="11"/><name val="Calibri"/></font>
            <font><b/><sz val="14"/><color rgb="FF17335F"/><name val="Calibri"/></font>
            <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
            <font><b/><sz val="11"/><name val="Calibri"/></font>
            <font><i/><sz val="10"/><color rgb="FF666666"/><name val="Calibri"/></font>
            </fonts>
            <fills count="4">
            <fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill>
            <fill><patternFill patternType="solid"><fgColor rgb="FF245A93"/></patternFill></fill>
            <fill><patternFill patternType="solid"><fgColor rgb="FFE8EEF6"/></patternFill></fill>
            </fills>
            <borders count="2"><border/>
            <border><left/><right/><top/><bottom style="thin"><color rgb="FFD0D5DD"/></bottom></border></borders>
            <cellStyleXfs count="1"><xf/></cellStyleXfs>
            <cellXfs count="10">
            <xf/>
            <xf fontId="1" applyFont="1"/>
            <xf fontId="2" fillId="2" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
            <xf borderId="1" applyBorder="1"/>
            <xf numFmtId="164" borderId="1" applyNumberFormat="1" applyBorder="1"/>
            <xf numFmtId="165" borderId="1" applyNumberFormat="1" applyBorder="1"/>
            <xf fontId="3" fillId="3" applyFont="1" applyFill="1"/>
            <xf numFmtId="164" fontId="3" fillId="3" applyNumberFormat="1" applyFont="1" applyFill="1"/>
            <xf numFmtId="165" fontId="3" fillId="3" applyNumberFormat="1" applyFont="1" applyFill="1"/>
            <xf fontId="4" applyFont="1"/>
            </cellXfs>
            </styleSheet>""";
}
