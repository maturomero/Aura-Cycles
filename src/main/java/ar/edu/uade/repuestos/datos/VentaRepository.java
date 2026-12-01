package ar.edu.uade.repuestos.datos;

import ar.edu.uade.repuestos.modelo.EstadoVenta;
import ar.edu.uade.repuestos.modelo.Venta;
import jakarta.ejb.Stateless;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Stateless
public class VentaRepository {
    @PersistenceContext(unitName = "repuestosPU")
    private EntityManager em;

    public Venta guardar(Venta venta) {
        if (venta.getId() == null) {
            em.persist(venta);
            return venta;
        }
        return em.merge(venta);
    }

    public Optional<Venta> porId(Long id) {
        return Optional.ofNullable(em.find(Venta.class, id));
    }

    // Dos confirmaciones del mismo pago al mismo tiempo: la segunda espera y ve la venta ya resuelta
    public Optional<Venta> porIdBloqueado(Long id) {
        Venta venta = em.find(Venta.class, id);
        if (venta != null) {
            em.refresh(venta, LockModeType.PESSIMISTIC_WRITE);  // relee con FOR UPDATE aunque ya estuviera cargada
        }
        return Optional.ofNullable(venta);
    }

    // Lectura con bloqueo: ve las ventas que otro pedido acaba de confirmar, aunque esta transaccion ya haya leido antes
    public Optional<Venta> pendienteRecienteDe(Long usuarioId, Long productoId, LocalDateTime desde) {
        return em.createQuery("select v from Venta v where v.usuario.id = :usuarioId and v.producto.id = :productoId"
                        + " and v.estado = :pendiente and v.fecha >= :desde order by v.id desc", Venta.class)
                 .setParameter("usuarioId", usuarioId)
                 .setParameter("productoId", productoId)
                 .setParameter("pendiente", EstadoVenta.PENDIENTE_PAGO)
                 .setParameter("desde", desde)
                 .setLockMode(LockModeType.PESSIMISTIC_READ)
                 .setMaxResults(1)
                 .getResultStream()
                 .findFirst();
    }

    public List<Venta> pendientesDePagoAntesDe(LocalDateTime limite) {
        return em.createNamedQuery("Venta.pendientesAntesDe", Venta.class)
                 .setParameter("pendiente", EstadoVenta.PENDIENTE_PAGO)
                 .setParameter("limite", limite)
                 .getResultList();
    }

    public List<Venta> porUsuario(Long usuarioId) {
        return em.createNamedQuery("Venta.porUsuario", Venta.class)
                 .setParameter("usuarioId", usuarioId)
                 .getResultList();
    }

    public boolean usuarioComproProducto(Long usuarioId, Long productoId) {
        Long cantidad = em.createNamedQuery("Venta.comproProducto", Long.class)
                          .setParameter("usuarioId", usuarioId)
                          .setParameter("productoId", productoId)
                          .setParameter("pagada", EstadoVenta.PAGADA)
                          .getSingleResult();
        return cantidad != null && cantidad > 0;
    }
}
