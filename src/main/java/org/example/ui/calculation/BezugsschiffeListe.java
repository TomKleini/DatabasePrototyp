package org.example.ui.calculation;

import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;
import javafx.stage.Stage;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

/**
 * Bezugsschiffe unter einem Gewichtungsbalken.
 *  - kompakt aufklappbar direkt in der Karte
 *  - "Großansicht" in eigenem, größenveränderbarem Fenster
 *    (Diagramm und Liste durch verschiebbare Leiste getrennt, aktualisiert sich live)
 *
 * Großansicht interaktiv:
 *  - Schiff in der Liste anklicken -> Punkt im Diagramm wird deutlich hervorgehoben
 *  - Punkt im Diagramm anklicken -> Schiff in der Liste wird markiert
 *  - Strg/Shift = mehrere, Esc oder Klick ins Leere = aufheben
 *  - andere Schiffe bleiben sichtbar, werden nur blasser
 *
 * Farben: nur der Abweichungswert ist farbig (grün ≤ 15 %, gelb 15–30 %, rot > 30 %).
 * Sortierung "Abweichung": nach Betrag, 1. Klick = ähnlichste zuerst.
 */
public class BezugsschiffeListe extends VBox {
    private static final double AUFFAELLIG_AB = 30.0;   // %
    private static final double GUT_BIS = 15.0;         // %
    private static final int MAX_SICHTBARE_ZEILEN = 8;
    private static final double ZEILENHOEHE = 24;
    private static final double ZEILENHOEHE_GROSS = 30;
    private static final int LINIEN_PUNKTE = 40;
    private static final DecimalFormat ZAHL = format("#,##0.#");
    private static final DecimalFormat FAKTOR = format("0.00");
    private static final DecimalFormat PROZENT = format("+0;-0");

    // Farben für die Punkt-Hervorhebung (inline, damit es ohne Zusatz-CSS funktioniert)
    private static final String FARBE_MARKIERUNG = "#f0b94a";
    private static final String FARBE_NORMAL = "#0e8a87";
    private static final String FARBE_AUFFAELLIG = "#e0475a";
    /** Gleiche Größe und runde Form für alle Punkte (verhindert Vierecke). */
    private static final String PUNKT_BASIS =
            "-fx-padding: 5px; -fx-background-radius: 999px;";

    public record Zeile(
            String schiff,
            Double bezugswert,
            Double kabelDb,
            Integer bezugsjahr,
            double zeitfaktor,
            Double prognose
    ) {
        public Double kabelHeute() {
            return kabelDb == null ? null : kabelDb * zeitfaktor;
        }

        /** (Formel − Schiff) / Schiff in %. Positiv = Formel schätzt zu hoch. */
        public Double abweichung() {
            Double ist = kabelHeute();
            if (ist == null || prognose == null || ist == 0) {
                return null;
            }
            return (prognose - ist) / ist * 100.0;
        }

        boolean auffaellig() {
            Double a = abweichung();
            return a != null && Math.abs(a) > AUFFAELLIG_AB;
        }
    }

    private final Button umschalter = new Button();
    private final Button grossansicht = new Button("⤢ Großansicht");
    private final VBox inhalt = new VBox(6);
    private final Ansicht klein = new Ansicht(false);

    private Ansicht gross;
    private Stage fenster;
    private final Label fensterTitel = new Label();
    private final Label fensterInfo = new Label();
    private final Label chipAnzahl = chip("chip-neutral");
    private final Label chipGut = chip("chip-gut");
    private final Label chipMittel = chip("chip-mittel");
    private final Label chipAuffaellig = chip("chip-hoch");
    private final Label chipMedian = chip("chip-akzent");

    private List<Zeile> letzteZeilen = List.of();
    private String letzterTitel = "Bezug";
    private DoubleUnaryOperator letzteFormel;
    private int anzahl;
    private long auffaellig;

    public BezugsschiffeListe() {
        getStyleClass().add("bezugsschiffe");
        setMinWidth(0);
        setSpacing(4);

        umschalter.getStyleClass().add("bezugsschiffe-toggle");
        umschalter.setOnAction(e -> setAufgeklappt(!inhalt.isVisible()));

        grossansicht.getStyleClass().add("bezugsschiffe-toggle");
        grossansicht.setTooltip(new Tooltip(
                "Diagramm und Liste in einem eigenen, größenveränderbaren Fenster öffnen"));
        grossansicht.setOnAction(e -> oeffneFenster());

        HBox leiste = new HBox(14, umschalter, grossansicht);
        leiste.setAlignment(Pos.CENTER_LEFT);

        inhalt.getStyleClass().add("bezugsschiffe-inhalt");
        inhalt.setMinWidth(0);
        inhalt.getChildren().addAll(klein.diagramm, klein.tabelle);
        setAufgeklappt(false);

        getChildren().addAll(leiste, inhalt);
    }

    /**
     * @param zeilen      Schiffe, die in die Einzelformel eingegangen sind
     * @param bezugTitel  z. B. "Fläche (m²)"
     * @param formel      Einzelformel: Bezugswert -> Kabel km (null = keine Linie)
     */
    public void setDaten(List<Zeile> zeilen, String bezugTitel, DoubleUnaryOperator formel) {
        List<Zeile> sortiert = new ArrayList<>(zeilen);
        sortiert.sort(Comparator.comparingDouble(
                (Zeile z) -> z.abweichung() == null ? -1 : Math.abs(z.abweichung())).reversed());
        anzahl = sortiert.size();
        auffaellig = sortiert.stream().filter(Zeile::auffaellig).count();
        letzteZeilen = sortiert;
        letzterTitel = bezugTitel;
        letzteFormel = formel;

        klein.fuelle(sortiert, bezugTitel, formel);
        if (gross != null) {
            gross.fuelle(sortiert, bezugTitel, formel);
            aktualisiereFenster();
        }

        umschalter.setTooltip(new Tooltip(auffaellig == 0
                ? "Keine auffälligen Schiffe"
                : auffaellig + " Schiff(e) weichen mehr als " + (int) AUFFAELLIG_AB + " % von der Formel ab"));
        aktualisiereText();
    }

    // ------------------------------------------------------------------
    // Großansicht (eigenes Fenster)
    // ------------------------------------------------------------------

    private void oeffneFenster() {
        if (fenster == null) {
            gross = new Ansicht(true);

            fensterTitel.getStyleClass().add("bezugsschiffe-fenster-titel");
            fensterInfo.getStyleClass().add("hint");
            fensterInfo.setWrapText(true);
            HBox chips = new HBox(8, chipAnzahl, chipGut, chipMittel, chipAuffaellig, chipMedian);
            chips.setAlignment(Pos.CENTER_LEFT);
            VBox kopf = new VBox(8, fensterTitel, chips, fensterInfo);
            kopf.getStyleClass().add("bezugsschiffe-kopf");

            SplitPane split = new SplitPane(gross.diagramm, gross.tabelle);
            split.setOrientation(Orientation.VERTICAL);
            split.setDividerPositions(0.55);
            split.getStyleClass().add("bezugsschiffe-split");

            BorderPane root = new BorderPane(split);
            root.setTop(kopf);
            BorderPane.setMargin(split, new Insets(14, 0, 0, 0));
            root.getStyleClass().addAll("content", "bezugsschiffe-fenster");

            fenster = new Stage();
            if (getScene() != null && getScene().getWindow() != null) {
                fenster.initOwner(getScene().getWindow());
            }
            fenster.setScene(new Scene(root, 1100, 760));
            fenster.setMinWidth(640);
            fenster.setMinHeight(480);
        }
        gross.fuelle(letzteZeilen, letzterTitel, letzteFormel);
        aktualisiereFenster();
        fenster.show();
        fenster.toFront();
    }

    private void aktualisiereFenster() {
        if (fenster == null) {
            return;
        }
        long gut = letzteZeilen.stream()
                .filter(z -> z.abweichung() != null && Math.abs(z.abweichung()) <= GUT_BIS).count();
        long mittel = letzteZeilen.stream().filter(z -> z.abweichung() != null
                && Math.abs(z.abweichung()) > GUT_BIS && Math.abs(z.abweichung()) <= AUFFAELLIG_AB).count();
        List<Double> abw = letzteZeilen.stream().map(Zeile::abweichung)
                .filter(a -> a != null).map(Math::abs).sorted().toList();
        String median = abw.isEmpty() ? "–" : ZAHL.format(abw.get(abw.size() / 2)) + " %";

        fenster.setTitle("Bezugsschiffe – " + letzterTitel);
        fensterTitel.setText("Bezugsschiffe – " + letzterTitel);
        chipAnzahl.setText(anzahl + " Schiffe");
        chipGut.setText("● " + gut + " gut (≤ " + (int) GUT_BIS + " %)");
        chipMittel.setText("● " + mittel + " mittel");
        chipAuffaellig.setText("● " + auffaellig + " auffällig (> " + (int) AUFFAELLIG_AB + " %)");
        chipMedian.setText("Median-Abweichung " + median);
        fensterInfo.setText("Mauszeiger auf eine Spaltenüberschrift erklärt die Spalte. "
                + "Schiff in der Liste oder Punkt im Diagramm anklicken, um es hervorzuheben "
                + "(Strg = mehrere, Esc = aufheben). "
                + "Die Leiste zwischen Diagramm und Liste lässt sich verschieben.");
    }

    // ------------------------------------------------------------------
    // Diagramm + Liste (einmal klein, einmal groß)
    // ------------------------------------------------------------------

    private static final class Ansicht {
        final boolean gross;
        final NumberAxis xAchse = new NumberAxis();
        final NumberAxis yAchse = new NumberAxis();
        final LineChart<Number, Number> diagramm = new LineChart<>(xAchse, yAchse);
        final TableView<Zeile> tabelle = new TableView<>();
        final TableColumn<Zeile, Double> bezugSpalte = new TableColumn<>("Bezug");
        /** Schiff -> Punkt im Diagramm. */
        final Map<Zeile, Node> punktVon = new IdentityHashMap<>();

        Ansicht(boolean gross) {
            this.gross = gross;
            baueDiagramm();
            baueTabelle();
            if (gross) {
                macheInteraktiv();
            }
        }

        void fuelle(List<Zeile> sortiert, String bezugTitel, DoubleUnaryOperator formel) {
            if (gross) {
                kopf(bezugSpalte, "Bezugsgröße\n" + bezugTitel,
                        "Wert des Schiffs, aus dem die Formel die Kabellänge schätzt.");
            } else {
                bezugSpalte.setText(bezugTitel);
            }
            tabelle.setItems(FXCollections.observableArrayList(sortiert));
            if (!gross) {
                int sichtbar = Math.min(Math.max(sortiert.size(), 1), MAX_SICHTBARE_ZEILEN);
                double hoehe = (sichtbar + 1) * ZEILENHOEHE + 4;
                tabelle.setPrefHeight(hoehe);
                tabelle.setMinHeight(hoehe);
                tabelle.setMaxHeight(hoehe);
            }
            xAchse.setLabel(bezugTitel);
            fuelleDiagramm(sortiert, formel);
            if (gross) {
                hebeHervor();
            }
        }

        // ---------- Interaktion ----------

        private void macheInteraktiv() {
            tabelle.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
            tabelle.getSelectionModel().getSelectedItems().addListener(
                    (ListChangeListener<Zeile>) c -> hebeHervor());
            tabelle.setOnKeyPressed(e -> {
                if (e.getCode() == KeyCode.ESCAPE) {
                    tabelle.getSelectionModel().clearSelection();
                }
            });
            diagramm.setOnMouseClicked(e -> {
                if (!(e.getTarget() instanceof Node n) || !punktVon.containsValue(n)) {
                    tabelle.getSelectionModel().clearSelection();
                }
            });
        }

        /**
         * Ausgewählte Punkte groß mit gelbem Ring, alle anderen blasser (aber sichtbar).
         * Die Größe wird über scale geändert (nicht über padding): das Diagramm
         * berechnet die Punktgröße nur beim Layout, sonst bliebe ein großes
         * "Viereck" stehen, wenn ein Punkt wieder abgewählt wird.
         */
        private void hebeHervor() {
            List<Zeile> auswahl = tabelle.getSelectionModel().getSelectedItems();
            boolean aktiv = !auswahl.isEmpty();
            punktVon.forEach((zeile, node) -> {
                String farbe = zeile.auffaellig() ? FARBE_AUFFAELLIG : FARBE_NORMAL;
                if (auswahl.contains(zeile)) {
                    node.setStyle(PUNKT_BASIS
                            + "-fx-background-color: " + FARBE_MARKIERUNG + ", white, " + farbe + ";"
                            + "-fx-background-insets: 0, 1.5, 3;"
                            + "-fx-effect: dropshadow(gaussian, " + FARBE_MARKIERUNG + ", 12, 0.5, 0, 0);");
                    node.setScaleX(2.0);
                    node.setScaleY(2.0);
                    node.setOpacity(1.0);
                    node.toFront();
                } else {
                    node.setStyle(PUNKT_BASIS
                            + "-fx-background-color: " + farbe + ", white;"
                            + "-fx-background-insets: 0, 2;");
                    node.setScaleX(1.0);
                    node.setScaleY(1.0);
                    node.setOpacity(aktiv ? 0.3 : 1.0);
                }
            });
        }

        private void waehleAus(Zeile z, boolean mehrfach) {
            var sel = tabelle.getSelectionModel();
            int index = tabelle.getItems().indexOf(z);
            if (!mehrfach) {
                sel.clearSelection();
                sel.select(index);
            } else if (sel.getSelectedItems().contains(z)) {
                sel.clearSelection(index);
            } else {
                sel.select(index);
            }
            tabelle.scrollTo(index);
        }

        // ---------- Diagramm ----------

        private void baueDiagramm() {
            diagramm.getStyleClass().add(gross ? "bezugsschiffe-chart-gross" : "bezugsschiffe-chart");
            diagramm.setAnimated(false);
            diagramm.setLegendVisible(false);
            diagramm.setCreateSymbols(true);
            diagramm.setPrefHeight(gross ? 420 : 220);
            diagramm.setMinHeight(gross ? 200 : 180);
            diagramm.setMinWidth(0);
            diagramm.setAxisSortingPolicy(LineChart.SortingPolicy.X_AXIS);
            xAchse.setForceZeroInRange(false);
            yAchse.setForceZeroInRange(false);
            yAchse.setLabel(gross ? "Kabellänge auf heute hochgerechnet [km]" : "Kabel heute [km]");
        }

        private void fuelleDiagramm(List<Zeile> zeilen, DoubleUnaryOperator formel) {
            diagramm.getData().clear();
            punktVon.clear();
            XYChart.Series<Number, Number> punkte = new XYChart.Series<>();
            double min = Double.MAX_VALUE;
            double max = -Double.MAX_VALUE;
            List<Zeile> zuPunkt = new ArrayList<>();
            for (Zeile z : zeilen) {
                if (z.bezugswert() == null || z.kabelHeute() == null) {
                    continue;
                }
                punkte.getData().add(new XYChart.Data<>(z.bezugswert(), z.kabelHeute()));
                zuPunkt.add(z);
                min = Math.min(min, z.bezugswert());
                max = Math.max(max, z.bezugswert());
            }
            XYChart.Series<Number, Number> linie = new XYChart.Series<>();
            if (formel != null && !zuPunkt.isEmpty()) {
                double schritt = (max - min) / (LINIEN_PUNKTE - 1);
                for (int i = 0; i < LINIEN_PUNKTE; i++) {
                    double x = schritt == 0 ? min : min + i * schritt;
                    double y = formel.applyAsDouble(x);
                    if (Double.isFinite(y)) {
                        linie.getData().add(new XYChart.Data<>(x, y));
                    }
                }
            }
            diagramm.getData().add(punkte);
            diagramm.getData().add(linie);
            if (punkte.getNode() != null) {
                punkte.getNode().setStyle("-fx-stroke: transparent;");
            }
            for (int i = 0; i < punkte.getData().size(); i++) {
                Node n = punkte.getData().get(i).getNode();
                if (n == null) {
                    continue;
                }
                Zeile z = zuPunkt.get(i);
                n.getStyleClass().add(z.auffaellig() ? "bezugsschiffe-punkt-rot" : "bezugsschiffe-punkt");
                Tooltip.install(n, new Tooltip(tooltipText(z)));
                if (gross) {
                    punktVon.put(z, n);
                    n.setCursor(Cursor.HAND);
                    n.setOnMouseClicked(e -> {
                        waehleAus(z, e.isControlDown() || e.isShiftDown());
                        e.consume();
                    });
                }
            }
            if (linie.getNode() != null) {
                linie.getNode().getStyleClass().add("bezugsschiffe-formel");
            }
            for (XYChart.Data<Number, Number> d : linie.getData()) {
                if (d.getNode() != null) {
                    d.getNode().setVisible(false);
                }
            }
        }

        // ---------- Tabelle ----------

        @SuppressWarnings("deprecation")
        private void baueTabelle() {
            tabelle.getStyleClass().add(gross ? "bezugsschiffe-table-gross" : "bezugsschiffe-table");
            tabelle.setFixedCellSize(gross ? ZEILENHOEHE_GROSS : ZEILENHOEHE);
            tabelle.setMinWidth(0);
            if (gross) {
                tabelle.setMinHeight(120);
            }
            tabelle.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
            tabelle.setPlaceholder(new Label("Keine Schiffe"));

            TableColumn<Zeile, String> schiff = new TableColumn<>("Schiff");
            schiff.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().schiff()));
            schiff.setCellFactory(c -> new TableCell<>() {
                @Override
                protected void updateItem(String s, boolean leer) {
                    super.updateItem(s, leer);
                    Zeile z = leer || getTableRow() == null ? null : getTableRow().getItem();
                    if (leer || s == null || z == null) {
                        setText(null);
                        setTooltip(null);
                        return;
                    }
                    setText(z.bezugsjahr() == null ? s + "  ⚠" : s);
                    setTooltip(new Tooltip(tooltipText(z)));
                }
            });
            if (gross) {
                schiff.setPrefWidth(260);
            }

            bezugSpalte.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().bezugswert()));
            bezugSpalte.setCellFactory(c -> zahlZelle());

            TableColumn<Zeile, Double> kabel = new TableColumn<>("Kabel heute [km]");
            kabel.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().kabelHeute()));
            kabel.setCellFactory(c -> zahlZelle());

            TableColumn<Zeile, Double> prognose = new TableColumn<>("Formel [km]");
            prognose.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().prognose()));
            prognose.setCellFactory(c -> zahlZelle());

            TableColumn<Zeile, Double> abw = new TableColumn<>("Abweichung");
            abw.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().abweichung()));
            // Sortierung nach Betrag: 1. Klick = ähnlichste zuerst, 2. Klick = größte zuerst.
            abw.setComparator((x, y) -> {
                if (x == null && y == null) return 0;
                if (x == null) return 1;
                if (y == null) return -1;
                return Double.compare(Math.abs(x), Math.abs(y));
            });
            abw.setSortType(TableColumn.SortType.ASCENDING);
            // Nur der WERT ist farbig, nicht die ganze Zeile
            abw.setCellFactory(c -> new TableCell<>() {
                @Override
                protected void updateItem(Double v, boolean leer) {
                    super.updateItem(v, leer);
                    getStyleClass().remove("bezugsschiffe-auffaellig");
                    setGraphic(null);
                    if (leer || v == null) {
                        setText(leer ? null : "–");
                        return;
                    }
                    double betrag = Math.abs(v);
                    if (gross) {
                        Label badge = new Label(PROZENT.format(v) + " %");
                        badge.getStyleClass().add("abw-badge");
                        badge.setStyle(badgeStil(betrag));
                        setText(null);
                        setGraphic(badge);
                    } else {
                        setText(PROZENT.format(v) + " %");
                        if (betrag > AUFFAELLIG_AB) {
                            getStyleClass().add("bezugsschiffe-auffaellig");
                        }
                    }
                }
            });

            if (gross) {
                kopf(schiff, "Referenzschiff", "Schiff aus der Datenbank, das in die Formel eingeflossen ist. "
                        + "⚠ = Bezugsjahr fehlt, Wert wurde nicht hochgerechnet.");
                kopf(kabel, "Kabel auf heute\nhochgerechnet [km]",
                        "Kabellänge aus der Datenbank × Zeitfaktor. Mit diesem Wert rechnet die Formel.");
                kopf(prognose, "Schätzung der\nFormel [km]",
                        "So viel Kabel sagt die Formel für dieses Schiff voraus "
                                + "(Bezugsgröße × Median-Verhältnis aller Schiffe).");
                kopf(abw, "Abweichung\nSchätzung ggü. real",
                        "(Schätzung − Kabel heute) / Kabel heute.\n"
                                + "+ = Formel schätzt zu hoch, − = Formel schätzt zu niedrig.\n"
                                + "Grün ≤ 15 %, Gelb 15–30 %, Rot > 30 % (auffällig).\n"
                                + "Sortieren: 1. Klick = ähnlichste zuerst.");
                abw.setPrefWidth(130);
            }

            tabelle.getColumns().add(schiff);
            tabelle.getColumns().add(bezugSpalte);

            if (gross) {
                TableColumn<Zeile, Double> kabelDb = new TableColumn<>();
                kopf(kabelDb, "Kabel laut\nDatenbank [km]",
                        "Kabellänge, wie sie im Projekt gespeichert ist (Angebot bzw. Real, je nach Reiter).");
                kabelDb.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().kabelDb()));
                kabelDb.setCellFactory(c -> zahlZelle());

                TableColumn<Zeile, String> jahr = new TableColumn<>();
                kopf(jahr, "Jahr des\nKabelwerts",
                        "Aus welchem Jahr der Kabelwert stammt (Angebots- bzw. Baujahr). "
                                + "Ohne Jahr wird nicht hochgerechnet.");
                jahr.setCellValueFactory(d -> new SimpleStringProperty(
                        d.getValue().bezugsjahr() == null ? "⚠ fehlt" : String.valueOf(d.getValue().bezugsjahr())));

                TableColumn<Zeile, String> faktor = new TableColumn<>();
                kopf(faktor, "Hochrechnung\nauf heute",
                        "Faktor, mit dem der alte Kabelwert auf heute umgerechnet wird, "
                                + "weil Schiffe heute mehr Kabel brauchen als früher.");
                faktor.setCellValueFactory(d -> new SimpleStringProperty(
                        "×" + FAKTOR.format(d.getValue().zeitfaktor())));

                tabelle.getColumns().add(kabelDb);
                tabelle.getColumns().add(jahr);
                tabelle.getColumns().add(faktor);
            }

            tabelle.getColumns().add(kabel);
            tabelle.getColumns().add(prognose);
            tabelle.getColumns().add(abw);
        }
    }

    // ------------------------------------------------------------------
    // Hilfen
    // ------------------------------------------------------------------

    /** Farbiges Badge je nach Abweichung (funktioniert in Hell und Dunkel). */
    private static String badgeStil(double betrag) {
        String bg, fg;
        if (betrag > AUFFAELLIG_AB) {
            bg = "rgba(224, 71, 90, 0.18)";  fg = "#d2384c";
        } else if (betrag > GUT_BIS) {
            bg = "rgba(240, 185, 74, 0.22)"; fg = "#b9831a";
        } else {
            bg = "rgba(31, 157, 99, 0.20)";  fg = "#1f9d63";
        }
        return "-fx-background-color: " + bg + "; -fx-text-fill: " + fg + ";"
                + "-fx-font-weight: bold; -fx-padding: 2 10; -fx-background-radius: 999;";
    }

    private void setAufgeklappt(boolean auf) {
        inhalt.setVisible(auf);
        inhalt.setManaged(auf);
        aktualisiereText();
    }

    private void aktualisiereText() {
        String pfeil = inhalt.isVisible() ? "▾ " : "▸ ";
        String text = pfeil + anzahl + " Bezugsschiffe " + (inhalt.isVisible() ? "ausblenden" : "anzeigen");
        if (auffaellig > 0) {
            text += "  (" + auffaellig + " auffällig)";
        }
        umschalter.setText(text);
        umschalter.setDisable(anzahl == 0);
        grossansicht.setDisable(anzahl == 0);
    }

    private static void kopf(TableColumn<Zeile, ?> spalte, String titel, String erklaerung) {
        Label l = new Label(titel);
        l.setWrapText(true);
        l.setTextAlignment(TextAlignment.LEFT);
        l.getStyleClass().add("spaltenkopf");
        Tooltip tip = new Tooltip(erklaerung);
        tip.setWrapText(true);
        tip.setMaxWidth(340);
        l.setTooltip(tip);
        spalte.setText("");
        spalte.setGraphic(l);
    }

    private static Label chip(String variante) {
        Label l = new Label();
        l.getStyleClass().addAll("bezugsschiffe-chip", variante);
        return l;
    }

    private static String tooltipText(Zeile z) {
        StringBuilder sb = new StringBuilder(z.schiff());
        sb.append("\nBezugsjahr: ").append(z.bezugsjahr() == null ? "⚠ fehlt" : z.bezugsjahr());
        sb.append("  (Faktor ×").append(FAKTOR.format(z.zeitfaktor())).append(")");
        sb.append("\nKabel DB: ").append(z.kabelDb() == null ? "–" : ZAHL.format(z.kabelDb())).append(" km");
        if (z.abweichung() != null) {
            sb.append("\nAbweichung Formel: ").append(PROZENT.format(z.abweichung())).append(" %");
        }
        return sb.toString();
    }

    private static TableCell<Zeile, Double> zahlZelle() {
        return new TableCell<>() {
            @Override
            protected void updateItem(Double v, boolean leer) {
                super.updateItem(v, leer);
                setText(leer ? null : v == null ? "–" : ZAHL.format(v));
            }
        };
    }

    private static DecimalFormat format(String muster) {
        return new DecimalFormat(muster, DecimalFormatSymbols.getInstance(Locale.GERMANY));
    }
}
