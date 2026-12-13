package sched.sdk.aplicacion;

import sched.sdk.dominio.FotoCatalogo;

/** Puerto de salida: el motor, visto desde el SDK (carga completa y stream de cambios). */
public interface Motor extends AutoCloseable {

    /**
     * {@code LoadCatalog}: reemplaza todo el catálogo del motor con esta foto, con este {@code seq}.
     *
     * @throws MotorNoDisponible si no se pudo hablar con el motor (se reintenta con espera creciente)
     * @throws CargaRechazada    si el motor rechazó los datos
     */
    void cargar(long seq, FotoCatalogo foto) throws MotorNoDisponible, CargaRechazada;

    /** Abre el stream {@code SyncChanges}. Se mantiene abierto mientras el agente corre. */
    CanalDeCambios abrirCambios() throws MotorNoDisponible;

    @Override
    void close();

    class MotorNoDisponible extends Exception {
        private static final long serialVersionUID = 1L;

        public MotorNoDisponible(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }

    class CargaRechazada extends Exception {
        private static final long serialVersionUID = 1L;

        public CargaRechazada(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }
}
