package org.example.database;

import java.sql.*;

public class Database {

    private static final String URL =
            "jdbc:sqlite:database.db";

    /** Spalten der Tabelle projects (für die Umstellung bestehender Datenbanken). */
    private static final String PROJECT_COLUMNS = """
            id, shipyard_id, ship_type_id, ship_name, project_status,
            length_m, width_m, volume_gt, area_sqm,
            cable_calculated_km, cable_offer_km, cable_actual_km,
            ring_cable_included, offer_date, order_date, construction_start,
            construction_end_planned, construction_end_actual,
            editor, evaluation, link, comments, evaluation_relevance,
            created_at, updated_at
            """;

    /**
     * Tabelle projects. ship_type_id und project_status sind optional,
     * damit Projekte auch ohne Kategorie/Schiffstyp/Status angelegt werden können.
     * %s = Tabellenname.
     */
    private static final String CREATE_PROJECTS = """
            CREATE TABLE IF NOT EXISTS %s (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                shipyard_id INTEGER,
                ship_type_id INTEGER,
                ship_name TEXT NOT NULL,
                project_status TEXT,
                length_m REAL,
                width_m REAL,
                volume_gt REAL,
                area_sqm REAL,
                cable_calculated_km REAL,
                cable_offer_km REAL,
                cable_actual_km REAL,
                ring_cable_included INTEGER NOT NULL DEFAULT 0,
                offer_date DATE,
                order_date DATE,
                construction_start DATE,
                construction_end_planned DATE,
                construction_end_actual DATE,
                editor TEXT,
                evaluation TEXT,
                link TEXT,
                comments TEXT,
                evaluation_relevance INTEGER NOT NULL DEFAULT 1,
                created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
                FOREIGN KEY (shipyard_id)
                    REFERENCES shipyards(id),
                FOREIGN KEY (ship_type_id)
                    REFERENCES ship_types(id)
            );
            """;

    public static Connection connect() throws SQLException {
        Connection connection = DriverManager.getConnection(URL);

        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
        }

        return connection;
    }

    public static void createTables() {

        String createShipyards = """
                CREATE TABLE IF NOT EXISTS shipyards (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE
                );
                """;

        String createShipTypes = """
                CREATE TABLE IF NOT EXISTS ship_types (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    category_id INTEGER NOT NULL,
                    name TEXT NOT NULL,
                    FOREIGN KEY (category_id)
                        REFERENCES ship_categories(id),
                    UNIQUE (category_id, name)
                );
                """;

        String createDepartments = """
                CREATE TABLE IF NOT EXISTS departments (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    code TEXT NOT NULL UNIQUE,
                    name TEXT NOT NULL
                );
                """;

        String createProjectDepartments = """
                CREATE TABLE IF NOT EXISTS project_departments (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    project_id INTEGER NOT NULL,
                    department_id INTEGER NOT NULL,
                    value TEXT,
                    FOREIGN KEY (project_id)
                        REFERENCES projects(id)
                        ON DELETE CASCADE,
                    FOREIGN KEY (department_id)
                        REFERENCES departments(id),
                    UNIQUE (project_id, department_id)
                );
                """;

        String createMetricTypes = """
                CREATE TABLE IF NOT EXISTS metric_types (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    code TEXT NOT NULL UNIQUE,
                    name TEXT NOT NULL,
                    unit TEXT
                );
                """;

        String createProjectMetrics = """
                CREATE TABLE IF NOT EXISTS project_metrics (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    project_id INTEGER NOT NULL,
                    metric_type_id INTEGER NOT NULL,
                    target_value REAL,
                    actual_value REAL,
                    FOREIGN KEY (project_id)
                        REFERENCES projects(id)
                        ON DELETE CASCADE,
                    FOREIGN KEY (metric_type_id)
                        REFERENCES metric_types(id),
                    UNIQUE (project_id, metric_type_id)
                );
                """;

        String createShipCategories = """
                CREATE TABLE IF NOT EXISTS ship_categories (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE
                );
                """;

        try (
                Connection connection = connect();
                Statement statement = connection.createStatement()
        ) {
            statement.execute(createShipyards);
            statement.execute(createShipCategories);
            statement.execute(createShipTypes);
            statement.execute(CREATE_PROJECTS.formatted("projects"));
            statement.execute(createDepartments);
            statement.execute(createProjectDepartments);
            statement.execute(createMetricTypes);
            statement.execute(createProjectMetrics);

            System.out.println("Alle Datenbanktabellen wurden erstellt.");
        } catch (SQLException exception) {
            System.err.println(
                    "Fehler beim Erstellen der Tabellen: "
                            + exception.getMessage()
            );
        }

        migrateProjectsOptionalFields();

        System.out.println(
                "Verwendete Datenbank: "
                        + new java.io.File("database.db").getAbsolutePath()
        );
    }

    /**
     * Bestehende Datenbanken: ship_type_id und project_status waren NOT NULL.
     * SQLite kann das nicht per ALTER ändern, daher wird die Tabelle einmalig
     * neu aufgebaut (offizielles SQLite-Vorgehen). Alle Daten und IDs bleiben erhalten.
     * Läuft nur, wenn die Umstellung noch nötig ist.
     */
    private static void migrateProjectsOptionalFields() {
        try (Connection connection = DriverManager.getConnection(URL)) {
            boolean needed = false;
            try (Statement s = connection.createStatement();
                 ResultSet r = s.executeQuery("PRAGMA table_info(projects)")) {
                while (r.next()) {
                    String name = r.getString("name");
                    if (("ship_type_id".equals(name) || "project_status".equals(name))
                            && r.getInt("notnull") == 1) {
                        needed = true;
                    }
                }
            }
            if (!needed) {
                return;
            }

            try (Statement s = connection.createStatement()) {
                s.execute("PRAGMA foreign_keys = OFF");      // muss VOR der Transaktion stehen
                connection.setAutoCommit(false);
                try {
                    s.execute("DROP TABLE IF EXISTS projects_new");
                    s.execute(CREATE_PROJECTS.formatted("projects_new"));
                    s.execute("INSERT INTO projects_new (" + PROJECT_COLUMNS + ") "
                            + "SELECT " + PROJECT_COLUMNS + " FROM projects");
                    s.execute("DROP TABLE projects");
                    s.execute("ALTER TABLE projects_new RENAME TO projects");
                    connection.commit();
                    System.out.println("Datenbank umgestellt: Kategorie/Schiffstyp/Status sind jetzt optional.");
                } catch (SQLException e) {
                    connection.rollback();
                    throw e;
                } finally {
                    connection.setAutoCommit(true);
                    s.execute("PRAGMA foreign_keys = ON");
                }
            }
        } catch (SQLException exception) {
            System.err.println(
                    "Umstellung der Projekttabelle fehlgeschlagen (Daten unverändert): "
                            + exception.getMessage()
            );
        }
    }

    public static void insertMasterData() {
        String departmentSql = """
                INSERT OR IGNORE INTO departments (code, name)
                VALUES (?, ?)
                """;

        String metricSql = """
                INSERT OR IGNORE INTO metric_types (code, name, unit)
                VALUES (?, ?, ?)
                """;

        String shipCategoriesSql = """
                INSERT OR IGNORE INTO ship_categories (name)
                VALUES (?)
                """;

        String shipyardSql = """
                INSERT OR IGNORE INTO shipyards (name)
                VALUES (?)
                """;

        String shipTypeSql = """
                INSERT OR IGNORE INTO ship_types (category_id, name)
                SELECT id, ?
                FROM ship_categories
                WHERE name = ?
                """;

        String[][] departments = {
                {"SES", "Drives"},
                {"SNE2", "Power Distribution"},
                {"SNE4", "Cable Systems"},
                {"SOB", "Baustelle"},
                {"SNE3", "Lighting"},
                {"SNE1", "Safety, Security, Entertainment"},
                {"SNA", "Automation"},
                {"ANCS", "NavCom"},
                {"DP", "DP System"},
                {"SPA", "Systems Architecture"}
        };

        String[][] metrics = {
                {"IO_COUNT", "IOs", "Stück"},
                {"LIGHTING_POINTS", "Brennstellen", "Stück"},
                {"CABLE_RECORDS", "Kabeldatensätze", "Stück"},
                {"CABLE_ENGINEERING_TIME",
                        "Engineering pro Kabeldatensatz", "Minuten"},
                {"CABLE_ROUTING_TIME",
                        "Routing pro Kabeldatensatz", "Minuten"},
                {"LIGHTING_POINT_TIME",
                        "Zeit pro Brennstelle", "Minuten"},
                {"IO_ENGINEERING_TIME",
                        "IO Engineering", "Minuten"},
                {"IO_DELIVERY_TIME",
                        "IO Abgabe", "Minuten"},
                {"FIRE_DETECTORS",
                        "Feuermelder", "Stück"},
                {"LIGHTING_INDOOR",
                        "Brennstellen Innenbeleuchtung", "Stück"},
                {"LIGHTING_OUTDOOR",
                        "Brennstellen Außenbeleuchtung", "Stück"},
                {"LIGHTING_SWITCH_SOCKET",
                        "Schalter/Steckdosen", "Stück"}
        };

        String[] shipCategories = {
                "Yachten", "Fähren & RoRo", "Container", "Cruise",
                "Forschung & Spezial", "Militär", "Conversion", "Wind"
        };

        String[] shipyards = {
                "A+R", "Crist", "Damen", "Fassmer", "FSG", "Kröger", "LWB", "Meyer",
                "MPC", "Neptun", "P+S", "Peene", "Sietas", "TKMS", "Western Shipyard"
        };

        String[][] shipTypes = {
                {"Forschung & Spezial", "Bohrschiff"},
                {"Forschung & Spezial", "Eisbrecher"},
                {"Forschung & Spezial", "Errichterschiff"},
                {"Forschung & Spezial", "Fischerei-Schutzboot"},
                {"Forschung & Spezial", "Forschungsschiff"},
                {"Forschung & Spezial", "Kabelleger"},
                {"Forschung & Spezial", "LNG Carrier"},
                {"Forschung & Spezial", "Polizei"},
                {"Forschung & Spezial", "Sailing Vessel"},
                {"Forschung & Spezial", "Saugbagger"},
                {"Forschung & Spezial", "Schadstoff-bekämpfer"},
                {"Forschung & Spezial", "Schwergut-/Dockschiff"},
                {"Forschung & Spezial", "Seeversuch Küste"},
                {"Forschung & Spezial", "Tanker"},
                {"Forschung & Spezial", "Unfallbekämpfungsschiff"},
                {"Forschung & Spezial", "VWFS"},
                {"Forschung & Spezial", "Zoll Einsatzschiff"},
                {"Forschung & Spezial", "Zollboot"}
        };

        try (Connection connection = connect()) {
            connection.setAutoCommit(false);

            try (PreparedStatement statement =
                         connection.prepareStatement(departmentSql)) {
                for (String[] department : departments) {
                    statement.setString(1, department[0]);
                    statement.setString(2, department[1]);
                    statement.addBatch();
                }
                statement.executeBatch();
            }

            try (PreparedStatement statement =
                         connection.prepareStatement(metricSql)) {
                for (String[] metric : metrics) {
                    statement.setString(1, metric[0]);
                    statement.setString(2, metric[1]);
                    statement.setString(3, metric[2]);
                    statement.addBatch();
                }
                statement.executeBatch();
            }

            try (PreparedStatement statement =
                         connection.prepareStatement(shipCategoriesSql)) {
                for (String shipCategorie : shipCategories) {
                    statement.setString(1, shipCategorie);
                    statement.addBatch();
                }
                statement.executeBatch();
            }

            try (PreparedStatement statement =
                         connection.prepareStatement(shipyardSql)) {
                for (String shipyard : shipyards) {
                    statement.setString(1, shipyard);
                    statement.addBatch();
                }
                statement.executeBatch();
            }

            try (PreparedStatement statement =
                         connection.prepareStatement(shipTypeSql)) {
                for (String[] shipType : shipTypes) {
                    statement.setString(1, shipType[1]);
                    statement.setString(2, shipType[0]);
                    statement.addBatch();
                }
                statement.executeBatch();
            }

            connection.commit();
            System.out.println("Stammdaten wurden eingefügt.");

        } catch (SQLException exception) {
            System.err.println(
                    "Fehler bei den Stammdaten: "
                            + exception.getMessage()
            );
        }
    }
}
