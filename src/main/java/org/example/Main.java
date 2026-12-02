package org.example;

import org.example.importer.ExcelImporter;
import org.example.model.Project;
import org.example.database.Database;
import org.example.repository.ProjectRepository;
import org.example.repository.KpiRepository;
import org.example.ui.project.ProjectOverviewView;
import org.example.ui.project.ProjectDetailsView;
import org.example.ui.project.ProjectFormView;
import org.example.ui.project.ProjectEditView;
import org.example.ui.calculation.KalkulationAuswahlView;

import atlantafx.base.theme.NordDark;
import atlantafx.base.theme.PrimerLight;

import javafx.application.Application;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.InputStream;
import java.net.URL;
import java.util.Objects;
import java.util.prefs.Preferences;

public class Main extends Application {

    /** Speichert die Wahl Hell/Dunkel dauerhaft pro Windows-Benutzer. */
    private static final Preferences PREFS = Preferences.userNodeForPackage(Main.class);
    private static final String PREF_DARK = "darkMode";

    /** Schriftdateien unter src/main/resources/org/example/fonts/ */
    private static final String[] FONT_FILES = {
            "Inter-Regular.ttf",
            "Inter-Medium.ttf",
            "Inter-SemiBold.ttf",
            "Inter-Bold.ttf"
    };

    /** Logo unter src/main/resources/org/example/logo.png (optional). */
    private static final String LOGO_PATH = "/org/example/logo.png";

    private static boolean darkMode;
    private static String appCss;
    private static Image logo;

    @Override
    public void start(Stage stage) {
        loadFonts();

        darkMode = PREFS.getBoolean(PREF_DARK, true);   // Standard: dunkel
        applyTheme();

        appCss = Objects.requireNonNull(Main.class.getResource("/org/example/app.css")).toExternalForm();
        logo = loadLogo();

        // Alle Dialogfenster automatisch im App-Design anzeigen
        styleAllDialogs();

        Database.createTables();
        Database.insertMasterData();

        /* Excel Importer zum testing. Uncomment to import data from an Excel file.
        ExcelImporter.importSheet(
                "C:\\Users\\tom.kleinikauf\\OneDrive - VINCI Energies\\Desktop\\Datenbank 2025-09-25 - Kopie.xlsx",
                "Forschung & Spezial"
        );
        */

        Label appTitle = new Label("Schiffdatensammlung");
        appTitle.getStyleClass().add("app-title");

        Button menuToggle = new Button("☰");
        menuToggle.getStyleClass().add("menu-toggle");

        HBox topBar = new HBox(12, menuToggle);
        if (logo != null) {
            ImageView logoView = new ImageView(logo);
            logoView.setFitHeight(28);
            logoView.setPreserveRatio(true);
            logoView.setSmooth(true);
            logoView.getStyleClass().add("app-logo");
            topBar.getChildren().add(logoView);
        }
        topBar.getChildren().add(appTitle);
        topBar.getStyleClass().add("top-bar");
        topBar.setAlignment(Pos.CENTER_LEFT);

        BorderPane root = new BorderPane();

        ProjectRepository repository = new ProjectRepository();
        ProjectOverviewView overviewView = new ProjectOverviewView(repository);
        ProjectDetailsView detailsView = new ProjectDetailsView();

        overviewView.setOnNewProject(() -> {
            ProjectFormView formView = new ProjectFormView(repository);
            formView.setOnCancel(() -> UiAnimations.showPage(root, overviewView));
            formView.setOnSaved(newProjectId -> {
                overviewView.reloadProjects();
                UiAnimations.showPage(root, overviewView);
            });
            root.setRight(null);
            UiAnimations.showPage(root, formView);
        });

        overviewView.setOnProjectOpen(project -> {
            detailsView.showProject(project);
            root.setRight(detailsView);
        });

        detailsView.setOnClose(() -> root.setRight(null));

        java.util.function.Consumer<Project> editProject = project -> {
            try {
                ProjectEditView editView = new ProjectEditView(repository, project.getId());
                editView.setOnCancel(() -> {
                    UiAnimations.showPage(root, overviewView);
                    detailsView.showProject(project);
                    root.setRight(detailsView);
                });
                editView.setOnSaved(id -> {
                    UiAnimations.showPage(root, overviewView);
                    root.setRight(null);
                    try {
                        overviewView.reloadProjects();
                        Project saved = overviewView.showSavedProject(id);
                        detailsView.showProject(saved);
                        root.setRight(detailsView);
                    } catch (RuntimeException e) {
                        showError(stage, "Projekt gespeichert", "Die Änderungen sind gespeichert. "
                                + "Die Übersicht konnte jedoch nicht neu geladen werden.", e);
                    }
                });
                root.setRight(null);
                UiAnimations.showPage(root, editView);
            } catch (RuntimeException e) {
                showError(stage, "Bearbeiten nicht möglich", "Das Projekt konnte nicht geladen werden.", e);
            }
        };
        overviewView.setOnProjectEdit(editProject);
        detailsView.setOnProjectEdit(editProject);

        Button overviewButton = new Button("Projekte");
        overviewButton.setOnAction(event -> {
            if (!allowNavigation(root)) return;
            UiAnimations.showPage(root, overviewView);
            root.setRight(null);
        });

        Button kpiButton = new Button("Kalkulation");
        Button powerBiButton = new Button("Power BI");

        KalkulationAuswahlView kalkulationAuswahlView =
                new KalkulationAuswahlView(new KpiRepository());

        kpiButton.setOnAction(event -> {
            if (!allowNavigation(root)) return;
            kalkulationAuswahlView.showStart();
            UiAnimations.showPage(root, kalkulationAuswahlView);
            root.setRight(null);
        });

        // Power BI kommt später.
        powerBiButton.setDisable(true);

        // ---------- Hell/Dunkel-Schalter unten in der Navigation ----------
        Button themeToggle = new Button();
        themeToggle.getStyleClass().add("theme-toggle");
        themeToggle.setId("theme-toggle");
        updateThemeButton(themeToggle);
        themeToggle.setOnAction(e -> {
            darkMode = !darkMode;
            PREFS.putBoolean(PREF_DARK, darkMode);
            applyTheme();
            updateThemeButton(themeToggle);
        });

        Region navSpacer = new Region();
        VBox.setVgrow(navSpacer, Priority.ALWAYS);

        VBox navigation = new VBox(10, overviewButton, kpiButton, powerBiButton, navSpacer, themeToggle);
        navigation.getStyleClass().add("navigation");

        Runnable toggleSidebar = UiAnimations.makeCollapsible(navigation, 175);
        menuToggle.setOnAction(e -> toggleSidebar.run());

        root.setTop(topBar);
        root.setLeft(navigation);
        root.setCenter(overviewView);

        Scene scene = new Scene(root, 1100, 650);
        scene.getStylesheets().add(appCss);

        stage.setTitle("Schiffdatensammlung");
        if (logo != null) {
            stage.getIcons().add(logo);
        }
        stage.setScene(scene);
        applyTheme();   // jetzt auch das Hauptfenster einfärben
        stage.setMinWidth(950);
        stage.setMinHeight(500);
        stage.setOnCloseRequest(event -> {
            if (!allowNavigation(root)) event.consume();
        });
        stage.show();
    }

    // ------------------------------------------------------------------
    // Hell / Dunkel
    // ------------------------------------------------------------------

    /** Setzt das AtlantaFX-Theme und die Klasse "dark" in ALLEN offenen Fenstern. */
    private static void applyTheme() {
        Application.setUserAgentStylesheet(darkMode
                ? new NordDark().getUserAgentStylesheet()
                : new PrimerLight().getUserAgentStylesheet());
        for (Window window : Window.getWindows()) {
            styleWindow(window);
        }
    }

    private static void updateThemeButton(Button button) {
        button.setText(darkMode ? "☀  Heller Modus" : "☾  Dunkler Modus");
    }

    // ------------------------------------------------------------------
    // Dialoge, Logo, Schrift
    // ------------------------------------------------------------------

    /** Jedes neue Fenster bekommt automatisch app.css, Hell/Dunkel und das Logo. */
    private static void styleAllDialogs() {
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                for (Window window : change.getAddedSubList()) {
                    styleWindow(window);
                    window.sceneProperty().addListener((o, alt, neu) -> styleWindow(window));
                }
            }
        });
    }

    private static void styleWindow(Window window) {
        Scene scene = window.getScene();
        if (scene == null) {
            return;
        }
        if (appCss != null && !scene.getStylesheets().contains(appCss)) {
            scene.getStylesheets().add(appCss);
        }
        Parent root = scene.getRoot();
        if (root != null) {
            root.getStyleClass().remove("dark");
            if (darkMode) {
                root.getStyleClass().add("dark");
            }
        }
        if (logo != null && window instanceof Stage stage && stage.getIcons().isEmpty()) {
            stage.getIcons().add(logo);
        }
    }

    private static Image loadLogo() {
        URL url = Main.class.getResource(LOGO_PATH);
        if (url == null) {
            System.err.println("Kein Logo gefunden (optional): " + LOGO_PATH);
            return null;
        }
        Image image = new Image(url.toExternalForm(), true);
        return image.isError() ? null : image;
    }

    private static void loadFonts() {
        for (String file : FONT_FILES) {
            try (InputStream in = Main.class.getResourceAsStream("/org/example/fonts/" + file)) {
                if (in == null) {
                    System.err.println("Schrift fehlt: /org/example/fonts/" + file);
                    continue;
                }
                if (Font.loadFont(in, 13) == null) {
                    System.err.println("Schrift konnte nicht geladen werden: " + file);
                }
            } catch (Exception e) {
                System.err.println("Fehler beim Laden der Schrift " + file + ": " + e.getMessage());
            }
        }
    }

    private boolean allowNavigation(BorderPane root) {
        return !(root.getCenter() instanceof ProjectEditView editView)
                || editView.confirmDiscardChanges();
    }

    private void showError(Stage owner, String title, String message, RuntimeException error) {
        error.printStackTrace();
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.initOwner(owner);
        alert.setTitle(title);
        alert.setHeaderText(message);
        alert.setContentText(error.getMessage() == null ? "Bitte die Konsolenausgabe prüfen." : error.getMessage());
        alert.showAndWait();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
