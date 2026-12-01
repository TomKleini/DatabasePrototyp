package org.example.ui.calculation;
import org.example.model.MatrixProjekt;
import org.example.repository.LightingSplitRepository;
import org.example.repository.MatrixRepository;
import org.example.calculation.RegressionRechenweg;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import javafx.scene.control.Alert;
import javafx.stage.FileChooser;
import org.example.calculation.LightingSplitCalculator;
import org.example.export.EstimateExcelWriter;
import org.example.export.EstimateReport;
import org.example.repository.LightingSplitRepository.Reference;
public class KombiSchaetzungCard extends VBox {
    private static final DecimalFormat ZAHL = format("#,##0.##");
    private static final DecimalFormat GENAU = format("#,##0.####");
    private static final DecimalFormat PROZENT = format("0.0");
    private enum Basis {
        IST("Ist"),
        SOLL("Soll"),
        IST_SONST_SOLL("Ist, sonst Soll");
        private final String text;
        Basis(String text) {
            this.text = text;
        }
        @Override
        public String toString() {
            return text;
        }
    }
    private record Bezug(
            String name,
            String einheit,
            String schluessel,
            boolean standard,
            String warnung
    ) {
    }
    private static final List<Bezug> BEZUEGE = List.of(
            new Bezug("Volumen", "GT", "volume_gt", true, null),
            new Bezug("Fläche", "m²", "area_sqm", true, null),
            new Bezug("Länge", "m", "length_m", false, null),
            new Bezug("Kabel berechnet", "km", "cable_calculated_km", false, null),
            new Bezug("Kabel Ist", "km", "cable_actual_km", false,
                    "Kabel Ist ist erst nach dem Bau bekannt und eignet sich "
                            + "nicht für ein Angebot, nur zur Analyse.")
    );
    private record Formel(
            Bezug bezug,
            int n,
            RegressionRechenweg.Methode methode,
            Map<String, Double> looPrognosen
    ) {
        Double fehler() {
            return methode == null ? null : methode.mape();
        }
    }
    private record Zeile(
            String bezug,
            Integer n,
            String methode,
            String formel,
            Double fehler,
            RegressionRechenweg.Fehlerkennzahlen kennzahlen,
            Double eingabe,
            Double schaetzung,
            Double gewicht,
            Double beitrag,
            boolean summe
    ) {
    }
    private record Aehnlich(
            int rang,
            String schiff,
            Map<Bezug, Double> werte,
            Map<Bezug, Double> abweichung,
            int verglichen,
            double aehnlichkeit,
            Double brennstellen,
            String quelle,
            Double hochgerechnet
    ) {
    }
    private static final int TOP_AEHNLICH = 5;
    private final MatrixRepository repository = new MatrixRepository();
    private List<MatrixProjekt> projekte = List.of();
    private final ComboBox<Basis> basisAuswahl = new ComboBox<>();
    private final Map<Bezug, CheckBox> auswahl = new LinkedHashMap<>();
    private final Map<Bezug, TextField> eingaben = new LinkedHashMap<>();
    private final TableView<Zeile> tabelle = new TableView<>();
    private final Label ergebnis = new Label();
    private final Label ergebnisHinweis = new Label();
    private final VBox gewichtUebersicht = new VBox(12);
    private final Label pruefung = new Label();
    private final GridPane kopfRaster = new GridPane();
    private final VBox ersteSchaetzung = new VBox(16);
    private boolean schmaleAnsicht;
    private final SchaetzungsVergleichCard methodenVergleich = new SchaetzungsVergleichCard();
    private final SchaetzungsVergleichCard schiffstypVergleich = new SchaetzungsVergleichCard(true);
    private final TableView<Aehnlich> aehnlichTabelle = new TableView<>();
    private final Label aehnlichHinweis = new Label();
    // Aufteilung Innen / Außen / Schalter-Steckdosen
    private final LightingSplitCard splitCard =
            new LightingSplitCard(new LightingSplitRepository());
    private String filterKategorie;
    private String filterSchiffstyp;
    private boolean filterNurRelevant;
    private final Button exportButton = new Button("Als Excel exportieren");
    private final Label exportStatus = new Label();
    // NEU: Pflichtfelder für den Export
    private final TextField exportErsteller = new TextField();
    private final TextField exportSchiffsname = new TextField();
    private Double letzteSchaetzung;
    public KombiSchaetzungCard() {
        setSpacing(16);
        setMinWidth(0);
        basisAuswahl.getItems().setAll(Basis.values());
        basisAuswahl.setValue(Basis.IST_SONST_SOLL);
        basisAuswahl.setOnAction(event -> neuRechnen());
        Label basisTitel = new Label("Brennstellenbasis der Referenzprojekte");
        basisTitel.getStyleClass().add("estimate-field-label");
        basisTitel.setLabelFor(basisAuswahl);
        basisAuswahl.setMaxWidth(Double.MAX_VALUE);
        basisAuswahl.setId("estimate-basis");
        VBox basisFeld = new VBox(6, basisTitel, basisAuswahl);
        GridPane eingabeRaster = new GridPane();
        eingabeRaster.setHgap(12);
        eingabeRaster.setVgap(12);
        eingabeRaster.getStyleClass().add("estimate-input-grid");
        ColumnConstraints bezugSpalte = new ColumnConstraints();
        bezugSpalte.setPercentWidth(58);
        ColumnConstraints wertSpalte = new ColumnConstraints();
        wertSpalte.setPercentWidth(42);
        wertSpalte.setHgrow(Priority.ALWAYS);
        eingabeRaster.getColumnConstraints().setAll(bezugSpalte, wertSpalte);
        eingabeRaster.addRow(0, feldLabel("Verwenden"), feldLabel("Neues Schiff"));
        int zeile = 1;
        for (Bezug b : BEZUEGE) {
            CheckBox box = new CheckBox(b.name() + " (" + b.einheit() + ")");
            box.setSelected(b.standard());
            box.setWrapText(true);
            box.setId("estimate-use-" + b.schluessel());
            box.setOnAction(event -> neuRechnen());
            if (b.warnung() != null) {
                Tooltip.install(box, new Tooltip(b.warnung()));
                box.setText(box.getText() + "  ⚠");
            }
            TextField feld = new TextField();
            feld.setPromptText(b.name() + " in " + b.einheit());
            feld.setPrefWidth(160);
            feld.setMinWidth(75);
            feld.setMaxWidth(Double.MAX_VALUE);
            feld.setId("estimate-input-" + b.schluessel());
            feld.setAccessibleText(b.name() + " des neuen Schiffs in " + b.einheit());
            feld.textProperty().addListener((obs, alt, neu) -> neuRechnen());
            auswahl.put(b, box);
            eingaben.put(b, feld);
            eingabeRaster.addRow(zeile++, box, feld);
        }
        baueTabelle();
        ergebnis.setId("estimate-result");
        ergebnis.getStyleClass().add("estimate-result-value");
        ergebnis.setWrapText(true);
        ergebnis.setText("–");
        ergebnisHinweis.setWrapText(true);
        ergebnisHinweis.getStyleClass().add("estimate-result-note");
        ergebnisHinweis.setText("Werte des neuen Schiffs eingeben, um die Brennstellen zu schätzen.");
        pruefung.setId("estimate-validation");
        pruefung.setWrapText(true);
        pruefung.getStyleClass().add("estimate-validation-text");
        Label erklaerung = new Label(
                "Formel: Brennstellen = Σ Gewicht × Einzelschätzung.  "
                        + "Gewicht = (1 / Fehler²) / Summe aller (1 / Fehler²). "
                        + "Eine Bezugsgröße mit halb so großem Prognosefehler "
                        + "bekommt viermal so viel Gewicht.");
        erklaerung.setWrapText(true);
        erklaerung.getStyleClass().add("estimate-body-text");
        Label aehnlichTitel = new Label("Ähnlichste Schiffe zu den eingegebenen Werten");
        aehnlichTitel.getStyleClass().add("estimate-section-title");
        aehnlichHinweis.setWrapText(true);
        aehnlichHinweis.getStyleClass().add("estimate-body-text");
        aehnlichTabelle.setPlaceholder(new Label("Werte des neuen Schiffs eingeben."));
        aehnlichTabelle.setMinWidth(0);
        aehnlichTabelle.setId("estimate-similar-ships");
        aehnlichTabelle.getStyleClass().add("estimate-table");
        tabelle.setMinWidth(0);
        tabelle.setId("estimate-methods");
        tabelle.getStyleClass().add("estimate-table");
        Label eingabeHinweis = beschreibung(
                "Ausgewählte Größen verwenden. Die Schätzung aktualisiert sich bei Eingabe automatisch.");
        VBox eingabeKarte = karte("Projektdaten", "Bezugsgrößen für das neue Schiff festlegen.",
                basisFeld, eingabeRaster, eingabeHinweis);
        Label ergebnisTitel = feldLabel("Geschätzte Brennstellen");
        ergebnisTitel.getStyleClass().add("estimate-result-title");
        VBox ergebnisFeld = new VBox(7, ergebnisTitel, ergebnis, ergebnisHinweis);
        ergebnisFeld.getStyleClass().add("estimate-result-panel");
        gewichtUebersicht.setId("estimate-weights");
        gewichtUebersicht.setMinWidth(0);
        zeigeGewichte();
        tabelle.getItems().addListener((ListChangeListener<Zeile>) aenderung -> zeigeGewichte());
        SVGPath infoSymbol = new SVGPath();
        infoSymbol.setContent(
                "M10 1 A9 9 0 1 0 10 19 A9 9 0 1 0 10 1 M10 5.5 V5.6 M10 9 V14"
        );
        infoSymbol.getStyleClass().add("estimate-detail-icon");
        Button methodenButton = new Button("Methoden und Details", infoSymbol);
        methodenButton.setId("estimate-details-toggle");
        methodenButton.getStyleClass().add("estimate-detail-button");
        methodenButton.setWrapText(true);
        methodenButton.setMinWidth(0);
        methodenButton.setAccessibleText("Methoden und Details anzeigen");
        Region kopfAbstand = new Region();
        HBox.setHgrow(kopfAbstand, Priority.ALWAYS);
        HBox prognoseKopf = new HBox(
                10, abschnitt("Schätzung"), kopfAbstand, methodenButton
        );
        prognoseKopf.setAlignment(Pos.CENTER_LEFT);

        // ---------- Export mit Pflichtfeldern ----------
        exportErsteller.setId("estimate-export-creator");
        exportErsteller.setPromptText("Name des Erstellers");
        exportErsteller.setMaxWidth(Double.MAX_VALUE);
        exportErsteller.textProperty().addListener((o, alt, neu) -> aktualisiereExport());
        exportSchiffsname.setId("estimate-export-ship");
        exportSchiffsname.setPromptText("Name des neuen Schiffs / Projekts");
        exportSchiffsname.setMaxWidth(Double.MAX_VALUE);
        exportSchiffsname.textProperty().addListener((o, alt, neu) -> aktualisiereExport());
        GridPane exportRaster = new GridPane();
        exportRaster.setHgap(12);
        exportRaster.setVgap(8);
        ColumnConstraints exportLinks = new ColumnConstraints();
        exportLinks.setPercentWidth(50);
        exportLinks.setHgrow(Priority.ALWAYS);
        ColumnConstraints exportRechts = new ColumnConstraints();
        exportRechts.setPercentWidth(50);
        exportRechts.setHgrow(Priority.ALWAYS);
        exportRaster.getColumnConstraints().setAll(exportLinks, exportRechts);
        exportRaster.addRow(0, feldLabel("Ersteller *"), feldLabel("Schiffsname *"));
        exportRaster.addRow(1, exportErsteller, exportSchiffsname);
        exportButton.setId("estimate-export");
        exportButton.getStyleClass().add("primary-button");
        exportButton.setDisable(true);
        exportButton.setOnAction(event -> exportiere());
        exportStatus.setWrapText(true);
        exportStatus.setMinWidth(0);
        exportStatus.getStyleClass().add("estimate-description");
        VBox exportZeile = new VBox(8, abschnitt("Export"), exportRaster, exportButton, exportStatus);
        exportZeile.setMinWidth(0);
        aktualisiereExport();

        VBox prognoseKarte = new VBox(
                12,
                prognoseKopf,
                beschreibung("Gewichtetes Ergebnis der verwendbaren Bezugsgrößen."),
                ergebnisFeld,
                splitCard,
                exportZeile,
                abschnitt("Gewichtung der Bezugsgrößen"),
                gewichtUebersicht
        );
        prognoseKarte.setMinWidth(0);
        prognoseKarte.getStyleClass().add("estimate-card");
        kopfRaster.setHgap(16);
        kopfRaster.setVgap(16);
        kopfRaster.setMinWidth(0);
        kopfRaster.getChildren().addAll(eingabeKarte, prognoseKarte);
        ordneKopfAn(900);
        ersteSchaetzung.widthProperty().addListener((o, alt, neu) -> ordneKopfAn(neu.doubleValue()));
        VBox methodenKarte = karte(
                "Methoden und Beiträge",
                "Formeln, Fehlerkennzahlen, Eingaben und Gewichte. "
                        + "Weitere Spalten durch horizontales Scrollen anzeigen.",
                erklaerung, tabelle);
        methodenKarte.setId("estimate-methods-details");
        methodenKarte.setVisible(false);
        methodenKarte.managedProperty().bind(methodenKarte.visibleProperty());
        methodenButton.setOnAction(event -> {
            boolean anzeigen = !methodenKarte.isVisible();
            methodenKarte.setVisible(anzeigen);
            methodenButton.setAccessibleText(anzeigen
                    ? "Methoden und Details ausblenden"
                    : "Methoden und Details anzeigen");
        });
        VBox pruefKarte = karte("Prüfung der kombinierten Schätzung",
                "Vergleich auf gemeinsamen historischen Projekten.", pruefung);
        VBox referenzKarte = new VBox(12, aehnlichTitel, aehnlichTabelle, aehnlichHinweis);
        referenzKarte.setMinWidth(0);
        referenzKarte.getStyleClass().add("estimate-card");
        ersteSchaetzung.getStyleClass().add("estimate-main");
        ersteSchaetzung.setId("estimate-main");
        ersteSchaetzung.setMinWidth(0);
        ersteSchaetzung.getChildren().addAll(kopfRaster, methodenKarte, pruefKarte, referenzKarte);
        var design = KombiSchaetzungCard.class.getResource("/org/example/schaetzung.css");
        if (design != null) {
            ersteSchaetzung.getStylesheets().add(design.toExternalForm());
        } else {
            System.err.println("Design-Datei fehlt: src/main/resources/org/example/schaetzung.css");
        }
        TitledPane vergleichBereich = new TitledPane("Zusätzlicher Methodenvergleich", methodenVergleich);
        vergleichBereich.setId("zusaetzlicher-methodenvergleich");
        vergleichBereich.setExpanded(false);
        vergleichBereich.setAnimated(false);
        TitledPane typVergleichBereich = new TitledPane("Vergleich mit Schiffstyp", schiffstypVergleich);
        typVergleichBereich.setId("schiffstyp-methodenvergleich");
        typVergleichBereich.setExpanded(false);
        typVergleichBereich.setAnimated(false);
        getChildren().addAll(ersteSchaetzung, vergleichBereich, typVergleichBereich);
    }
    /** Wie KorrelationsMatrixCard.setFilter: null = alle. */
    public void setFilter(String kategorie, String schiffstyp, boolean nurRelevant) {
        this.filterKategorie = kategorie;
        this.filterSchiffstyp = schiffstyp;
        this.filterNurRelevant = nurRelevant;
        try {
            projekte = repository.lade(kategorie, schiffstyp, nurRelevant);
        } catch (RuntimeException e) {
            projekte = List.of();
            pruefung.setText("Fehler beim Laden: " + e.getMessage());
        }
        neuRechnen();
    }
    void setProjekte(List<MatrixProjekt> projekte) {
        this.projekte = projekte == null ? List.of() : projekte;
        neuRechnen();
    }
    private void neuRechnen() {
        List<Formel> formeln = new ArrayList<>();
        for (Bezug b : BEZUEGE) {
            if (auswahl.get(b).isSelected()) {
                formeln.add(rechneFormel(b));
            }
        }
        Map<Bezug, Double> roh = new HashMap<>();
        for (Formel f : formeln) {
            if (f.fehler() != null) {
                roh.put(f.bezug(), 1 / Math.pow(Math.max(f.fehler(), 0.5), 2));
            }
        }
        double summeRoh = 0;
        for (Formel f : formeln) {
            if (roh.containsKey(f.bezug()) && eingabe(f.bezug()) != null) {
                summeRoh += roh.get(f.bezug());
            }
        }
        List<Zeile> zeilen = new ArrayList<>();
        double kombiniert = 0;
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        int verwendet = 0;
        for (Formel f : formeln) {
            Double x = eingabe(f.bezug());
            RegressionRechenweg.Methode m = f.methode();
            Double schaetzung = (m != null && x != null) ? m.prognose(x) : null;
            Double gewicht = (schaetzung != null && roh.containsKey(f.bezug()) && summeRoh > 0)
                    ? roh.get(f.bezug()) / summeRoh
                    : null;
            Double beitrag = gewicht == null ? null : gewicht * schaetzung;
            if (beitrag != null) {
                kombiniert += beitrag;
                min = Math.min(min, schaetzung);
                max = Math.max(max, schaetzung);
                verwendet++;
            }
            zeilen.add(new Zeile(
                    f.bezug().name() + " (" + f.bezug().einheit() + ")",
                    f.n(),
                    m == null ? "zu wenige Schiffe" : m.name(),
                    m == null ? "–" : formelText(m, f.bezug()),
                    f.fehler(), m == null ? null : m.fehlerkennzahlen(),
                    x, schaetzung, gewicht, beitrag, false));
        }
        if (verwendet > 0) {
            zeilen.add(new Zeile("Kombiniert", null, "", "Σ Beitrag",
                    null, null, null, null, 1.0, kombiniert, true));
        }
        tabelle.getItems().setAll(zeilen);
        passeHoeheAn(tabelle);
        if (verwendet == 0) {
            ergebnis.setText("–");
            ergebnisHinweis.setText("Werte des neuen Schiffs eingeben, um die Brennstellen zu schätzen.");
        } else {
            ergebnis.setText(ZAHL.format(Math.round(kombiniert)));
            String text = "Gewichtete Schätzung aus den verwendbaren Eingaben.";
            if (verwendet > 1) {
                text = "Einzelschätzungen von " + ZAHL.format(Math.round(min))
                        + " bis " + ZAHL.format(Math.round(max)) + ".";
            }
            ergebnisHinweis.setText(text);
        }
        letzteSchaetzung = verwendet > 0 ? kombiniert : null;
        aktualisiereExport();
        try {
            splitCard.update(
                    verwendet > 0 ? kombiniert : null,
                    filterKategorie,
                    filterSchiffstyp,
                    filterNurRelevant
            );
        } catch (RuntimeException e) {
            System.err.println("Aufteilung konnte nicht berechnet werden: " + e.getMessage());
        }
        pruefung.setText(pruefText(formeln, roh));
        fuelleAehnlich();
        Map<String, Double> vergleichEingaben = new LinkedHashMap<>();
        for (Bezug b : BEZUEGE) {
            Double x = eingabe(b);
            if (auswahl.get(b).isSelected() && x != null) {
                vergleichEingaben.put(b.schluessel(), x);
            }
        }
        methodenVergleich.setKontext(projekte, vergleichEingaben,
                SchaetzungsVergleich.Basis.valueOf(basisAuswahl.getValue().name()));
        schiffstypVergleich.setKontext(projekte, vergleichEingaben,
                SchaetzungsVergleich.Basis.valueOf(basisAuswahl.getValue().name()));
    }
    /** Export nur möglich mit Schätzung UND ausgefüllten Pflichtfeldern. */
    private void aktualisiereExport() {
        boolean schaetzung = letzteSchaetzung != null;
        boolean ersteller = !exportErsteller.getText().isBlank();
        boolean schiff = !exportSchiffsname.getText().isBlank();
        exportButton.setDisable(!(schaetzung && ersteller && schiff));
        markiere(exportErsteller, !ersteller);
        markiere(exportSchiffsname, !schiff);
        List<String> fehlt = new ArrayList<>();
        if (!schaetzung) fehlt.add("eine Schätzung");
        if (!ersteller) fehlt.add("den Ersteller");
        if (!schiff) fehlt.add("den Schiffsnamen");
        if (!fehlt.isEmpty()) {
            exportStatus.setText("Für den Export bitte " + String.join(", ", fehlt) + " angeben.");
        } else if (exportStatus.getText() == null || exportStatus.getText().startsWith("Für den Export")) {
            exportStatus.setText("");
        }
    }
    private static void markiere(TextField feld, boolean fehlt) {
        feld.setStyle(fehlt ? "-fx-border-color: #d9822b; -fx-border-radius: 4;" : "");
    }
    private Formel rechneFormel(Bezug b) {
        List<RegressionRechenweg.Punkt> punkte = new ArrayList<>();
        for (MatrixProjekt p : projekte) {
            Double x = p.wert(b.schluessel());
            Double y = brennstellen(p);
            if (x != null && x > 0 && y != null) {
                punkte.add(new RegressionRechenweg.Punkt(p.schiff(), "", x, y));
            }
        }
        RegressionRechenweg.Ergebnis e = RegressionRechenweg.berechne(punkte);
        RegressionRechenweg.Methode beste = e == null ? null : e.beste();
        Map<String, Double> loo = new HashMap<>();
        if (beste != null) {
            for (RegressionRechenweg.LooZeile z : beste.loo()) {
                if (z.prognose() != null) {
                    loo.put(z.punkt().name(), z.prognose());
                }
            }
        }
        return new Formel(b, punkte.size(), beste, loo);
    }
    private Double brennstellen(MatrixProjekt p) {
        Double ist = p.wert("LIGHTING_POINTS:ist");
        Double soll = p.wert("LIGHTING_POINTS:soll");
        return switch (basisAuswahl.getValue()) {
            case IST -> ist;
            case SOLL -> soll;
            case IST_SONST_SOLL -> ist != null ? ist : soll;
        };
    }
    private String pruefText(List<Formel> formeln, Map<Bezug, Double> roh) {
        List<Formel> nutzbar = formeln.stream()
                .filter(f -> roh.containsKey(f.bezug()))
                .toList();
        if (nutzbar.isEmpty()) {
            return "Für keine Bezugsgröße gibt es genug Schiffe (mindestens 3), "
                    + "um einen Prognosefehler und damit ein Gewicht zu berechnen.";
        }
        if (nutzbar.size() == 1) {
            return "Nur eine Bezugsgröße mit Prognosefehler, daher keine Kombination. "
                    + "Gewicht 100 %.";
        }
        List<RegressionRechenweg.LooZeile> kombiLoo = new ArrayList<>();
        List<List<RegressionRechenweg.LooZeile>> einzelLoo = new ArrayList<>();
        for (int i = 0; i < nutzbar.size(); i++) {
            einzelLoo.add(new ArrayList<>());
        }
        int anzahl = 0;
        for (MatrixProjekt p : projekte) {
            Double y = brennstellen(p);
            if (y == null || !Double.isFinite(y)) {
                continue;
            }
            double[] prognosen = new double[nutzbar.size()];
            boolean alle = true;
            for (int i = 0; i < nutzbar.size(); i++) {
                Double prognose = nutzbar.get(i).looPrognosen().get(p.schiff());
                if (prognose == null || !Double.isFinite(prognose)) {
                    alle = false;
                    break;
                }
                prognosen[i] = prognose;
            }
            if (!alle) {
                continue;
            }
            double wert = 0;
            double gewichtSumme = 0;
            for (int i = 0; i < nutzbar.size(); i++) {
                double w = roh.get(nutzbar.get(i).bezug());
                wert += w * prognosen[i];
                gewichtSumme += w;
                einzelLoo.get(i).add(pruefZeile(p, y, prognosen[i]));
            }
            kombiLoo.add(pruefZeile(p, y, wert / gewichtSumme));
            anzahl++;
        }
        StringBuilder sb = new StringBuilder();
        if (anzahl < 3) {
            sb.append("Nur ").append(anzahl).append(" alte Schiffe haben Werte für alle "
                    + "gewählten Bezugsgrößen. Ob die Kombination genauer ist als eine "
                    + "einzelne Bezugsgröße, lässt sich damit noch nicht fair prüfen.");
        } else {
            RegressionRechenweg.Fehlerkennzahlen kombiKennzahlen =
                    RegressionRechenweg.fehlerkennzahlen(kombiLoo);
            int besteIndex = 0;
            List<RegressionRechenweg.Fehlerkennzahlen> einzelKennzahlen = einzelLoo.stream()
                    .map(RegressionRechenweg::fehlerkennzahlen).toList();
            for (int i = 1; i < nutzbar.size(); i++) {
                Double fehler = einzelKennzahlen.get(i).mape();
                Double bisher = einzelKennzahlen.get(besteIndex).mape();
                if (fehler != null && (bisher == null || fehler < bisher)) {
                    besteIndex = i;
                }
            }
            Double besterEinzel = einzelKennzahlen.get(besteIndex).mape();
            String besteName = nutzbar.get(besteIndex).bezug().name();
            sb.append("Prüfung auf denselben ").append(anzahl)
                    .append(" alten Schiffen (alle mit jeder gewählten Bezugsgröße): ");
            for (int i = 0; i < nutzbar.size(); i++) {
                sb.append('\n').append(nutzbar.get(i).bezug().name()).append(" allein: ")
                        .append(fehlerText(einzelKennzahlen.get(i)));
            }
            sb.append("\nKombination: ").append(fehlerText(kombiKennzahlen));
            Double kombiFehler = kombiKennzahlen.mape();
            if (kombiFehler != null && besterEinzel != null) {
                sb.append(kombiFehler < besterEinzel
                        ? "\nIn dieser näherungsweisen Prüfung hat die Kombination den kleineren MAPE."
                        : "\nIn dieser näherungsweisen Prüfung hat die Kombination keinen kleineren MAPE als "
                        + besteName + ".");
            }
            sb.append("\nNäherung: Methodenauswahl und Gewichte stammen aus allen Schiffen. "
                    + "Dies ist noch keine unabhängig geprüfte Prognosegüte.");
        }
        long wenige = nutzbar.stream().filter(f -> f.n() < 6).count();
        if (wenige > 0) {
            sb.append("\nAchtung: Mindestens eine Formel beruht auf weniger als 6 Schiffen. "
                    + "Gewichte und Ergebnis sind dann nur eine grobe Richtung.");
        }
        return sb.toString();
    }
    private static RegressionRechenweg.LooZeile pruefZeile(
            MatrixProjekt p, double referenz, double prognose) {
        double abweichung = prognose - referenz;
        return new RegressionRechenweg.LooZeile(
                new RegressionRechenweg.Punkt(p.schiff(), "Referenz", 0, referenz),
                prognose, abweichung,
                referenz == 0 ? null : abweichung / referenz * 100);
    }
    private static String fehlerText(RegressionRechenweg.Fehlerkennzahlen f) {
        return "MAPE " + fehlerZahl(f.mape()) + " %, MdAPE " + fehlerZahl(f.mdape())
                + " %, MAE " + fehlerZahl(f.mae()) + " Brennstellen, max. "
                + fehlerZahl(f.maxAbsolut()) + " Brennstellen / "
                + fehlerZahl(f.maxProzent()) + " % ("
                + f.nAbsolut() + "/" + f.nGesamt() + " absolut, "
                + f.nProzent() + " prozentual).";
    }
    private static String fehlerZahl(Double wert) {
        return wert == null ? "–" : ZAHL.format(wert);
    }
    private void fuelleAehnlich() {
        List<Bezug> genutzt = BEZUEGE.stream()
                .filter(b -> auswahl.get(b).isSelected() && eingabe(b) != null)
                .toList();
        baueAehnlichSpalten(genutzt);
        if (genutzt.isEmpty()) {
            aehnlichTabelle.getItems().clear();
            aehnlichHinweis.setText("");
            passeHoeheAn(aehnlichTabelle);
            return;
        }
        record Kandidat(MatrixProjekt p, Map<Bezug, Double> werte,
                        Map<Bezug, Double> abw, double abstand, double faktor) {
        }
        List<Kandidat> kandidaten = new ArrayList<>();
        for (MatrixProjekt p : projekte) {
            Map<Bezug, Double> werte = new LinkedHashMap<>();
            Map<Bezug, Double> abw = new LinkedHashMap<>();
            double summeQuadrate = 0;
            double summeFaktor = 0;
            for (Bezug b : genutzt) {
                Double alt = p.wert(b.schluessel());
                if (alt == null || alt <= 0) {
                    continue;
                }
                double neu = eingabe(b);
                double rel = (alt - neu) / neu;
                werte.put(b, alt);
                abw.put(b, rel * 100);
                summeQuadrate += rel * rel;
                summeFaktor += neu / alt;
            }
            if (!werte.isEmpty()) {
                double abstand = Math.sqrt(summeQuadrate / werte.size());
                kandidaten.add(new Kandidat(p, werte, abw, abstand,
                        summeFaktor / werte.size()));
            }
        }
        kandidaten.sort((a, b) -> a.werte().size() != b.werte().size()
                ? Integer.compare(b.werte().size(), a.werte().size())
                : Double.compare(a.abstand(), b.abstand()));
        List<Aehnlich> zeilen = new ArrayList<>();
        int rang = 1;
        for (Kandidat k : kandidaten.subList(0, Math.min(TOP_AEHNLICH, kandidaten.size()))) {
            Double ist = k.p().wert("LIGHTING_POINTS:ist");
            Double bs = brennstellen(k.p());
            String quelle = bs == null ? "" : basisAuswahl.getValue() == Basis.SOLL ? "Soll"
                    : ist != null ? "Ist" : "Soll";
            zeilen.add(new Aehnlich(
                    rang++,
                    k.p().schiff(),
                    k.werte(),
                    k.abw(),
                    k.werte().size(),
                    Math.max(0, 100 * (1 - k.abstand())),
                    bs,
                    quelle,
                    bs == null ? null : bs * k.faktor()));
        }
        aehnlichTabelle.getItems().setAll(zeilen);
        passeHoeheAn(aehnlichTabelle);
        aehnlichHinweis.setText("Ähnlichkeit = 100 % minus die mittlere Abweichung "
                + "der eingegebenen Werte. Abw. % = wie viel größer (+) oder kleiner (−) "
                + "das alte Schiff ist. „Hochgerechnet“ = Brennstellen des alten Schiffs "
                + "proportional auf die Größe des neuen umgerechnet; das ist eine grobe "
                + "Gegenprobe zur Schätzung oben. Gezeigt werden die "
                + TOP_AEHNLICH + " ähnlichsten von " + kandidaten.size() + " Schiffen.");
    }
    private void baueAehnlichSpalten(List<Bezug> genutzt) {
        List<TableColumn<Aehnlich, ?>> spalten = new ArrayList<>();
        spalten.add(zahlSpalte("Rang", a -> (double) a.rang(), ZAHL, 60));
        spalten.add(textSpalte("Schiff", Aehnlich::schiff, 170));
        for (Bezug b : genutzt) {
            spalten.add(zahlSpalte(b.name() + " (" + b.einheit() + ")",
                    a -> a.werte().get(b), ZAHL, 125));
            spalten.add(zahlSpalte("Abw. %", a -> a.abweichung().get(b), PROZENT, 75));
        }
        spalten.add(zahlSpalte("Ähnlichkeit %", Aehnlich::aehnlichkeit, PROZENT, 110));
        spalten.add(textSpalte("Werte verglichen",
                a -> a.verglichen() + " von " + genutzt.size(), 140));
        spalten.add(zahlSpalte("Brennstellen", Aehnlich::brennstellen, ZAHL, 105));
        spalten.add(textSpalte("Quelle", Aehnlich::quelle, 60));
        spalten.add(zahlSpalte("Hochgerechnet", Aehnlich::hochgerechnet, ZAHL, 130));
        aehnlichTabelle.getColumns().setAll(spalten);
    }
    private void baueTabelle() {
        tabelle.getColumns().setAll(List.of(
                textSpalte("Bezugsgröße", Zeile::bezug, 150),
                zahlSpalte("n", z -> z.n() == null ? null : (double) z.n(), ZAHL, 60),
                textSpalte("Beste Methode", Zeile::methode, 170),
                textSpalte("Formel", Zeile::formel, 250),
                zahlSpalte("MAPE (%)", Zeile::fehler, PROZENT, 110),
                zahlSpalte("MdAPE (%)", z -> z.kennzahlen() == null ? null : z.kennzahlen().mdape(),
                        PROZENT, 110),
                zahlSpalte("MAE (Brennstellen)", z -> z.kennzahlen() == null ? null : z.kennzahlen().mae(),
                        ZAHL, 155),
                zahlSpalte("Max. Fehler (Brennstellen)",
                        z -> z.kennzahlen() == null ? null : z.kennzahlen().maxAbsolut(), ZAHL, 185),
                zahlSpalte("Max. Fehler (%)",
                        z -> z.kennzahlen() == null ? null : z.kennzahlen().maxProzent(), PROZENT, 135),
                textSpalte("LOO-Prüfumfang", z -> z.kennzahlen() == null ? ""
                        : z.kennzahlen().nAbsolut() + "/" + z.kennzahlen().nGesamt()
                        + " absolut; " + z.kennzahlen().nProzent() + " prozentual", 240),
                zahlSpalte("Eingabe", Zeile::eingabe, ZAHL, 100),
                zahlSpalte("Einzelschätzung", Zeile::schaetzung, ZAHL, 125),
                zahlSpalte("Gewicht %", z -> z.gewicht() == null ? null : z.gewicht() * 100,
                        PROZENT, 90),
                zahlSpalte("Beitrag", Zeile::beitrag, ZAHL, 100)
        ));
        tabelle.setRowFactory(t -> new TableRow<>() {
            @Override
            protected void updateItem(Zeile item, boolean empty) {
                super.updateItem(item, empty);
                setStyle(!empty && item != null && item.summe()
                        ? "-fx-font-weight: bold;" : "");
            }
        });
        tabelle.setPlaceholder(new Label("Mindestens eine Bezugsgröße auswählen."));
    }
    private static String formelText(RegressionRechenweg.Methode m, Bezug b) {
        String x = b.name();
        if (m.name().startsWith("Median")) {
            return GENAU.format(m.b()) + " × " + x;
        }
        return ZAHL.format(m.a()) + (m.b() < 0 ? " − " : " + ")
                + GENAU.format(Math.abs(m.b())) + " × " + x;
    }
    private Double eingabe(Bezug b) {
        String text = eingaben.get(b).getText();
        if (text == null || text.isBlank()) {
            return null;
        }
        String s = text.trim().replace(" ", "");
        if (s.contains(",")) {
            s = s.replace(".", "").replace(',', '.');
        } else if (s.matches("[1-9]\\d{0,2}(\\.\\d{3})+")) {
            s = s.replace(".", "");
        }
        try {
            double wert = Double.parseDouble(s);
            return Double.isFinite(wert) && wert > 0 ? wert : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
    /** Zeigt nur bereits berechnete Werte der vorhandenen Methodentabelle. */
    private void zeigeGewichte() {
        gewichtUebersicht.getChildren().clear();
        for (Zeile zeile : tabelle.getItems()) {
            if (zeile.summe() || zeile.gewicht() == null || !Double.isFinite(zeile.gewicht())) {
                continue;
            }
            String prozent = PROZENT.format(zeile.gewicht() * 100) + " %";
            Label name = feldLabel(zeile.bezug());
            Label wert = feldLabel(prozent);
            Region abstand = new Region();
            HBox.setHgrow(abstand, Priority.ALWAYS);
            HBox beschriftung = new HBox(8, name, abstand, wert);
            beschriftung.setAlignment(Pos.CENTER_LEFT);
            ProgressBar balken = new ProgressBar(zeile.gewicht());
            balken.setMaxWidth(Double.MAX_VALUE);
            balken.setAccessibleText(zeile.bezug() + ": Gewicht " + prozent);
            balken.getStyleClass().add("estimate-weight-bar");
            Label beitrag = beschreibung("Einzelschätzung: " + ZAHL.format(zeile.schaetzung())
                    + " · Gewichteter Beitrag: " + ZAHL.format(zeile.beitrag()) + " Brennstellen");
            gewichtUebersicht.getChildren().add(new VBox(5, beschriftung, balken, beitrag));
        }
        if (gewichtUebersicht.getChildren().isEmpty()) {
            gewichtUebersicht.getChildren().add(
                    beschreibung("Gewichte erscheinen, sobald eine Einzelschätzung möglich ist."));
        }
    }
    private void ordneKopfAn(double breite) {
        boolean schmal = breite < 760;
        if (kopfRaster.getColumnConstraints().isEmpty() || schmal != schmaleAnsicht) {
            schmaleAnsicht = schmal;
            ColumnConstraints links = new ColumnConstraints();
            links.setPercentWidth(schmal ? 100 : 44);
            kopfRaster.getColumnConstraints().setAll(links);
            if (!schmal) {
                ColumnConstraints rechts = new ColumnConstraints();
                rechts.setPercentWidth(56);
                kopfRaster.getColumnConstraints().add(rechts);
            }
            GridPane.setConstraints(kopfRaster.getChildren().get(0), 0, 0);
            GridPane.setConstraints(kopfRaster.getChildren().get(1),
                    schmal ? 0 : 1, schmal ? 1 : 0);
            for (Node node : kopfRaster.getChildren()) {
                GridPane.setHgrow(node, Priority.ALWAYS);
            }
        }
    }
    private static VBox karte(String titel, String untertitel, Node... inhalt) {
        VBox box = new VBox(12, abschnitt(titel), beschreibung(untertitel));
        box.setMinWidth(0);
        box.getStyleClass().add("estimate-card");
        box.getChildren().addAll(inhalt);
        return box;
    }
    private static Label abschnitt(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add("estimate-section-title");
        return label;
    }
    private static Label beschreibung(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add("estimate-description");
        return label;
    }
    private static Label feldLabel(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add("estimate-field-label");
        return label;
    }
    private static <T> TableColumn<T, String> textSpalte(
            String titel, Function<T, String> wert, double breite) {
        TableColumn<T, String> spalte = new TableColumn<>(titel);
        spalte.setCellValueFactory(c -> new SimpleStringProperty(wert.apply(c.getValue())));
        spalte.setPrefWidth(breite);
        spalte.setSortable(false);
        return spalte;
    }
    private static <T> TableColumn<T, Double> zahlSpalte(
            String titel, Function<T, Double> wert, DecimalFormat format, double breite) {
        TableColumn<T, Double> spalte = new TableColumn<>(titel);
        spalte.setCellValueFactory(c -> new SimpleObjectProperty<>(wert.apply(c.getValue())));
        spalte.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(Double item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : format.format(item));
                setAlignment(Pos.CENTER_RIGHT);
            }
        });
        spalte.setPrefWidth(breite);
        spalte.setSortable(false);
        return spalte;
    }
    private static void passeHoeheAn(TableView<?> t) {
        double zeile = 28;
        t.setFixedCellSize(zeile);
        int anzahl = Math.max(1, t.getItems().size());
        double hoehe = zeile * anzahl + 32 + 30;
        t.setPrefHeight(hoehe);
        t.setMinHeight(hoehe);
        t.setMaxHeight(hoehe);
    }
    private static DecimalFormat format(String muster) {
        return new DecimalFormat(muster, DecimalFormatSymbols.getInstance(Locale.GERMANY));
    }
    private void exportiere() {
        if (letzteSchaetzung == null) {
            exportStatus.setText("Noch keine Schätzung vorhanden.");
            return;
        }
        String ersteller = exportErsteller.getText().trim();
        String schiff = exportSchiffsname.getText().trim();
        if (ersteller.isEmpty() || schiff.isEmpty()) {
            aktualisiereExport();
            (ersteller.isEmpty() ? exportErsteller : exportSchiffsname).requestFocus();
            return;
        }
        LocalDateTime jetzt = LocalDateTime.now();
        FileChooser dialog = new FileChooser();
        dialog.setTitle("Schätzung als Excel speichern");
        dialog.setInitialFileName(EstimateReport.defaultFileName(schiff, jetzt));
        dialog.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Excel-Datei (*.xlsx)", "*.xlsx"));
        File datei = dialog.showSaveDialog(
                getScene() == null ? null : getScene().getWindow());
        if (datei == null) {
            return;
        }
        Path ziel = datei.toPath();
        if (!ziel.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            ziel = ziel.resolveSibling(ziel.getFileName() + ".xlsx");
        }
        try {
            EstimateExcelWriter.write(EstimateReport.build(sammleExport(jetzt, ersteller, schiff)), ziel);
            exportStatus.setText("Gespeichert: " + ziel);
        } catch (IOException | RuntimeException e) {
            exportStatus.setText("Export fehlgeschlagen.");
            Alert alert = new Alert(Alert.AlertType.ERROR,
                    "Die Datei konnte nicht gespeichert werden. "
                            + "Ist sie in Excel geöffnet?\n\n" + e.getMessage());
            alert.setHeaderText("Export fehlgeschlagen");
            alert.showAndWait();
        }
    }
    private EstimateReport.Input sammleExport(LocalDateTime zeit, String ersteller, String schiff) {
        List<EstimateReport.Size> groessen = new ArrayList<>();
        for (Bezug b : BEZUEGE) {
            groessen.add(new EstimateReport.Size(
                    b.name(), b.einheit(), auswahl.get(b).isSelected(), eingabe(b)));
        }
        List<EstimateReport.Method> methoden = new ArrayList<>();
        for (Zeile z : tabelle.getItems()) {
            RegressionRechenweg.Fehlerkennzahlen k = z.kennzahlen();
            methoden.add(new EstimateReport.Method(
                    z.bezug(), z.n(), z.methode(), z.formel(),
                    z.fehler(), k == null ? null : k.mdape(), k == null ? null : k.mae(),
                    z.eingabe(), z.schaetzung(), z.gewicht(), z.beitrag(), z.summe()));
        }
        String kategorie = normalisiere(filterKategorie);
        String schiffstyp = normalisiere(filterSchiffstyp);
        List<Reference> refs = new LightingSplitRepository()
                .findReferences(kategorie, schiffstyp, filterNurRelevant, true);   // Ist-Werte
        LightingSplitCalculator.Result aufteilung = letzteSchaetzung == null
                ? null
                : LightingSplitCalculator.calculate(letzteSchaetzung, refs);
        List<String> aufteilungSchiffe = refs.stream().map(Reference::shipName).toList();
        List<Bezug> genutzt = BEZUEGE.stream()
                .filter(b -> auswahl.get(b).isSelected() && eingabe(b) != null)
                .toList();
        List<String> aehnlichSpalten = new ArrayList<>();
        for (Bezug b : genutzt) {
            aehnlichSpalten.add(b.name() + " (" + b.einheit() + ")");
        }
        List<EstimateReport.Similar> aehnliche = new ArrayList<>();
        for (Aehnlich a : aehnlichTabelle.getItems()) {
            List<Double> werte = new ArrayList<>();
            List<Double> abweichungen = new ArrayList<>();
            for (Bezug b : genutzt) {
                werte.add(a.werte().get(b));
                abweichungen.add(a.abweichung().get(b));
            }
            aehnliche.add(new EstimateReport.Similar(
                    a.rang(), a.schiff(), werte, abweichungen, a.verglichen(),
                    a.aehnlichkeit(), a.brennstellen(), a.quelle(), a.hochgerechnet()));
        }
        List<EstimateReport.Project> referenzen = new ArrayList<>();
        for (MatrixProjekt p : projekte) {
            List<Double> groessenWerte = new ArrayList<>();
            for (Bezug b : BEZUEGE) {
                groessenWerte.add(p.wert(b.schluessel()));
            }
            Double punkte = brennstellen(p);
            String quelle = punkte == null ? ""
                    : basisAuswahl.getValue() == Basis.SOLL ? "Soll"
                    : p.wert("LIGHTING_POINTS:ist") != null ? "Ist" : "Soll";
            referenzen.add(new EstimateReport.Project(
                    p.schiff(), groessenWerte, punkte, quelle,
                    p.wert("LIGHTING_INDOOR:ist"),
                    p.wert("LIGHTING_OUTDOOR:ist"),
                    p.wert("LIGHTING_SWITCH_SOCKET:ist")));
        }
        return new EstimateReport.Input(
                zeit, ersteller, schiff,
                kategorie, schiffstyp, filterNurRelevant,
                basisAuswahl.getValue().toString(),
                groessen, letzteSchaetzung, ergebnisHinweis.getText(),
                methoden, pruefung.getText(),
                aufteilung, aufteilungSchiffe,
                aehnlichSpalten, aehnliche, aehnlichHinweis.getText(),
                referenzen);
    }
    private static String normalisiere(String wert) {
        if (wert == null || wert.isBlank()
                || wert.trim().toLowerCase(Locale.GERMAN).startsWith("alle")) {
            return null;
        }
        return wert.trim();
    }
}
