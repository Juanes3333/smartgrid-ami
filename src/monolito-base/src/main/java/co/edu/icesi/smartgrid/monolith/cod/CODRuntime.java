package co.edu.icesi.smartgrid.monolith.cod;

import co.edu.icesi.smartgrid.monolith.Datagram;
import co.edu.icesi.smartgrid.monolith.ReadingRepository;

import java.nio.file.Path;

/**
 * Arma la consola del COD dentro del proceso del monolito: topología, {@link CODModel} (cargado con el último estado
 * persistido de cada medidor), {@link CODMonitoringObserver}, {@link UserManagement} y {@link CODController}.
 * <p>Variables de entorno: {@code AMI_TOPOLOGY_DIR} (carpeta con circuitos.csv, transformadores.csv y medidores.csv;
 * sin ella no se levanta el COD), {@code AMI_COD_PORT} (8081), {@code AMI_COD_BIND} (127.0.0.1),
 * {@code AMI_COD_ADMIN_USER} (admin) y {@code AMI_COD_ADMIN_PASSWORD} (para crear el administrador inicial; nunca en
 * archivos). Los usuarios van en la base del monolito (o en memoria en modo {@code memory}).
 */
public final class CODRuntime implements AutoCloseable {

    private final CODModel model;
    private final CODController controller;
    private final UserManagement users;

    private CODRuntime(CODModel model, CODController controller, UserManagement users) {
        this.model = model;
        this.controller = controller;
        this.users = users;
    }

    /** Devuelve null si no está configurada la topología (el monolito sigue funcionando sin consola). */
    public static CODRuntime startFromEnv(ReadingRepository repo, boolean memory) throws Exception {
        String dir = System.getenv("AMI_TOPOLOGY_DIR");
        if (dir == null || dir.isBlank()) {
            System.out.println("[COD] AMI_TOPOLOGY_DIR no configurada: la consola del COD no se inicia");
            return null;
        }
        TopologyCatalog catalog = TopologyCatalog.load(Path.of(dir));
        CODModel model = new CODModel(catalog);
        int restored = 0;
        for (ReadingRepository.DeviceState s : repo.latestStates()) {
            model.apply(s.meterId(), s.transformerId(), s.measuredAt(), s.eventCode());
            restored++;
        }
        CODMonitoringObserver observer = new CODMonitoringObserver();
        model.addListener(observer);
        UserManagement users = memory ? UserManagement.inMemory() : UserManagement.jdbc(
                env("AMI_DB_URL", "jdbc:postgresql://localhost:5432/smartgrid"), env("AMI_DB_USER", "smartgrid"),
                System.getenv("AMI_DB_PASSWORD"));
        String adminPass = System.getenv("AMI_COD_ADMIN_PASSWORD");
        String adminUser = env("AMI_COD_ADMIN_USER", "admin");
        if (adminPass != null && !adminPass.isBlank() && users.bootstrapAdmin(adminUser, adminPass)) {
            System.out.println("[COD] administrador inicial creado: " + adminUser);
        }
        if (users.list().isEmpty()) {
            System.out.println("[COD] no hay usuarios: configure AMI_COD_ADMIN_PASSWORD para crear el administrador");
        }
        CODController controller = new CODController(model, observer, users, false);
        controller.start(env("AMI_COD_BIND", "127.0.0.1"), Integer.parseInt(env("AMI_COD_PORT", "8081")));
        System.out.printf("[COD] consola en http://%s:%d/ (%d circuitos, %d transformadores, %d medidores; %d estados restaurados)%n",
                env("AMI_COD_BIND", "127.0.0.1"), controller.port(), catalog.circuits().size(),
                catalog.transformers().size(), catalog.meters().size(), restored);
        return new CODRuntime(model, controller, users);
    }

    /** Refleja en la consola un datagrama ya persistido (el mismo hilo síncrono que lo guardó). */
    public void onPersisted(Datagram d) {
        model.apply(d.meter(), d.transformer(), d.timestamp(), d.event());
    }

    public CODModel model() {
        return model;
    }

    public int port() {
        return controller.port();
    }

    @Override
    public void close() {
        controller.stop();
        users.close();
    }

    private static String env(String n, String d) {
        String v = System.getenv(n);
        return v == null || v.isBlank() ? d : v;
    }
}
