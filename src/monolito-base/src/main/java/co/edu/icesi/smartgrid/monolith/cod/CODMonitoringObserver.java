package co.edu.icesi.smartgrid.monolith.cod;

import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * {@code CODMonitoringObserver}: observador concreto del {@link CODModel} (patrón Observer). Por cada cambio arma el
 * mensaje y lo entrega a cada consola conectada que supervisa ese circuito (filtro por zona asignada). Cada consola
 * tiene su propio buffer acotado y su hilo de envío (Server-Sent Events): una consola lenta no frena la recepción de
 * datagramas; si se llena su buffer, se desconecta y el navegador se reconecta y pide de nuevo el estado completo.
 */
public final class CODMonitoringObserver implements CODModel.GridStateListener {

    /** Una consola conectada. */
    public static final class Subscriber {
        private final Set<String> circuits; // null = todos (administrador)
        private final BlockingQueue<String> queue = new ArrayBlockingQueue<>(2000);
        private volatile boolean overflow;

        Subscriber(Set<String> circuits) {
            this.circuits = circuits;
        }

        boolean wants(String circuitId) {
            return circuits == null || circuits.contains(circuitId);
        }

        void offer(String msg) {
            if (!queue.offer(msg)) overflow = true;
        }

        /** Siguiente mensaje, o null si no hubo nada en {@code waitMs} (para enviar un latido). */
        public String next(long waitMs) throws InterruptedException {
            return queue.poll(waitMs, TimeUnit.MILLISECONDS);
        }

        public boolean overflowed() {
            return overflow;
        }
    }

    private final CopyOnWriteArrayList<Subscriber> subscribers = new CopyOnWriteArrayList<>();

    public Subscriber subscribe(Set<String> circuits) {
        Subscriber s = new Subscriber(circuits);
        subscribers.add(s);
        return s;
    }

    public void unsubscribe(Subscriber s) {
        subscribers.remove(s);
    }

    public int connected() {
        return subscribers.size();
    }

    @Override
    public void onGridChange(CODModel.GridChange change) {
        if (subscribers.isEmpty()) return;
        String msg = CODModel.changeJson(change);
        for (Subscriber s : subscribers) {
            if (s.wants(change.circuitId())) s.offer(msg);
        }
    }
}
