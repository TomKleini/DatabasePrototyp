package org.example.ui.calculation;

import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleUnaryOperator;

/**
 * Aufklappbarer Bereich unter einem Gewichtungsbalken:
 *  1. Diagramm: Bezugsschiffe als Punkte + Einzelformel als Linie
 *     (rote Punkte = Abweichung > 30 %)
 *  2. Liste: nur die relevanten Werte je Schiff
 *
 * Die Instanz wird von der Card wiederverwendet, damit der
 * Auf-/Zugeklappt-Zustand beim Tippen erhalten bleibt.
 */
public class BezugsschiffeListe extends VBox {

    private static final double AUFFAELLIG_AB = 30.0;   // %
    private static final int MAX_SICHTBARE_ZEILEN = 8;
    private static final double ZEILENHOEHE = 24;
    private static final int LINIEN_PUNKTE = 40;

    private static final DecimalFormat ZAHL = format("#,##0.#");
    private static final DecimalFormat FAKTOR = format("0.00");
    private static final DecimalFormat PROZENT = format("+0;-0");

    /**
     * @param kabelDb    Kabellänge aus der DB (roh)
     * @param bezugsjahr null = kein Jahr
     * @param zeitfaktor 1.0 = keine Hochrechnung
     * @param prognose   Wert der Einzelformel für dieses Schiff
     */
    public record Zeile(
            String schiff,
            Double bezugswert,
            Double kabelDb,
            Integer bezugsjahr,
            double zeitfaktor,
            Double prognose
    ) {
        /** Kabellänge, mit der die Regression rechnet (DB-Wert × Zeitfaktor). */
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
    private final VBox inhalt = new VBox(6);

    private final NumberAxis xAchse = new NumberAxis();
    private final NumberAxis yAchse = new NumberAxis();
    private final LineChart<Number, Number> diagramm = new LineChart<>(xAchse, yAchse);

    private final TableView<Zeile> tabelle = new TableView<>();
    private final TableColumn<Zeile, Double> bezugSpalte = new TableColumn<>("Bezug");

    private int anzahl;
    private long auffaellig;

    public BezugsschiffeListe() {
        getStyleClass().add("bezugsschiffe");
        setMinWidth(0);
        setSpacing(4);

        umschalter.getStyleClass().add("bezugsschiffe-toggle");
        umschalter.setOnAction(e -> setAufgeklappt(!inhalt.isVisible()));

        baueDiagramm();
        baueTabelle();

        inhalt.getStyleClass().add("bezugsschiffe-inhalt");
        inhalt.setMinWidth(0);
        inhalt.getChildren().addAll(diagramm, tabelle);
        setAufgeklappt(false);

        getChildren().addAll(umschalter, inhalt);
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

        // Liste
        bezugSpalte.setText(bezugTitel);
        tabelle.setItems(FXCollections.observableArrayList(sortiert));
        int sichtbar = Math.min(Math.max(anzahl, 1), MAX_SICHTBARE_ZEILEN);
        double hoehe = (sichtbar + 1) * ZEILENHOEHE + 4;
        tabelle.setPrefHeight(hoehe);
        tabelle.setMinHeight(hoehe);
        tabelle.setMaxHeight(hoehe);

        // Diagramm
        xAchse.setLabel(bezugTitel);
        fuelleDiagramm(sortiert, formel);

        umschalter.setTooltip(new Tooltip(auffaellig == 0
                ? "Keine auffälligen Schiffe"
                : auffaellig + " Schiff(e) weichen mehr als " + (int) AUFFAELLIG_AB + " % von der Formel ab"));
        aktualisiereText();
    }

    // ------------------------------------------------------------------
    // Diagramm
    // ------------------------------------------------------------------

    private void baueDiagramm() {
        diagramm.getStyleClass().add("bezugsschiffe-chart");
        diagramm.setAnimated(false);
        diagramm.setLegendVisible(false);
        diagramm.setCreateSymbols(true);
        diagramm.setPrefHeight(220);
        diagramm.setMinHeight(180);
        diagramm.setMinWidth(0);
        diagramm.setAxisSortingPolicy(LineChart.SortingPolicy.X_AXIS);
        xAchse.setForceZeroInRange(false);
        yAchse.setForceZeroInRange(false);
        yAchse.setLabel("Kabel heute [km]");
    }

    private void fuelleDiagramm(List<Zeile> zeilen, DoubleUnaryOperator formel) {
        diagramm.getData().clear();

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

        // Schiffe: nur Punkte, keine Verbindungslinie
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
        }

        // Formel: nur Linie, keine Symbole
        if (linie.getNode() != null) {
            linie.getNode().getStyleClass().add("bezugsschiffe-formel");
        }
        for (XYChart.Data<Number, Number> d : linie.getData()) {
            if (d.getNode() != null) {
                d.getNode().setVisible(false);
            }
        }
    }

    // ------------------------------------------------------------------
    // Liste (nur relevante Spalten)
    // ------------------------------------------------------------------

    @SuppressWarnings("deprecation")
    private void baueTabelle() {
        tabelle.getStyleClass().add("bezugsschiffe-table");
        tabelle.setFixedCellSize(ZEILENHOEHE);
        tabelle.setMinWidth(0);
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

        bezugSpalte.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().bezugswert()));
        bezugSpalte.setCellFactory(c -> zahlZelle());

        TableColumn<Zeile, Double> kabel = new TableColumn<>("Kabel [km]");
        kabel.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().kabelHeute()));
        kabel.setCellFactory(c -> zahlZelle());

        TableColumn<Zeile, Double> prognose = new TableColumn<>("Formel [km]");
        prognose.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().prognose()));
        prognose.setCellFactory(c -> zahlZelle());

        TableColumn<Zeile, Double> abw = new TableColumn<>("Abw.");
        abw.setCellValueFactory(d -> new SimpleObjectProperty<>(d.getValue().abweichung()));
        abw.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(Double v, boolean leer) {
                super.updateItem(v, leer);
                getStyleClass().remove("bezugsschiffe-auffaellig");
                if (leer || v == null) {
                    setText(leer ? null : "–");
                    return;
                }
                setText(PROZENT.format(v) + " %");
                if (Math.abs(v) > AUFFAELLIG_AB) {
                    getStyleClass().add("bezugsschiffe-auffaellig");
                }
            }
        });

        tabelle.getColumns().add(schiff);
        tabelle.getColumns().add(bezugSpalte);
        tabelle.getColumns().add(kabel);
        tabelle.getColumns().add(prognose);
        tabelle.getColumns().add(abw);
    }

    // ------------------------------------------------------------------
    // Hilfen
    // ------------------------------------------------------------------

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
