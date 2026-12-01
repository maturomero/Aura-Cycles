"""Eje C: se apaga el broker durante la demo y se vuelve a levantar; DLQ y reproceso."""
import pathlib
import subprocess

from playwright.sync_api import Error as ErrorDelNavegador

from conftest import aprobar, comprar, compose, esperar, modo_mp, pedir_devolucion, sql, ultima_venta

JAVIER = 4


def _aprobar(page, codigo):
    # Al apagar o prender el broker Docker cambia la red y Chrome puede cortar la navegacion (ERR_NETWORK_CHANGED)
    try:
        aprobar(page, codigo)
    except ErrorDelNavegador:
        aprobar(page, codigo)


def test_broker_apagado_no_deja_nada_a_medias_y_se_recupera_solo(abrir):
    javier = abrir("javier@mail.com")
    comprar(javier, 8)  # sillin: tiene garantia (camaras y pastillas no)
    javier.click("#pagar")
    javier.wait_for_load_state()
    codigo = pedir_devolucion(javier, ultima_venta(JAVIER)[0], "MEDIDA_INCORRECTA", "")
    dev = int(codigo[4:])

    mod = abrir("mod@mail.com")
    compose("stop", "artemis")
    try:
        _aprobar(mod, codigo)
        assert "la mensajer" in mod.content()
        assert sql(f"select estado from devolucion where id={dev}") == "PENDIENTE"
    finally:
        compose("start", "artemis")

    def aprobada():
        if sql(f"select estado from devolucion where id={dev}") == "PENDIENTE":
            try:
                aprobar(mod, codigo)
            except ErrorDelNavegador:
                pass  # se vuelve a mirar la base y, si sigue pendiente, se reintenta en 5 s
        return sql(f"select estado from devolucion where id={dev}") != "PENDIENTE"

    assert esperar(aprobada, 60, 5)
    assert esperar(lambda: sql(f"select estado from devolucion where id={dev}") == "REEMBOLSADA", 40)


def test_un_mensaje_pendiente_sobrevive_al_reinicio_del_broker(abrir):
    javier = abrir("javier@mail.com")
    comprar(javier, 8)
    javier.click("#pagar")
    javier.wait_for_load_state()
    codigo = pedir_devolucion(javier, ultima_venta(JAVIER)[0], "MEDIDA_INCORRECTA", "")
    dev = int(codigo[4:])

    # Mercado Pago caido: la devolucion queda aprobada y el reembolso queda esperando en el broker
    mod = abrir("mod@mail.com")
    modo_mp("error")
    try:
        _aprobar(mod, codigo)
        assert esperar(lambda: sql(f"select estado from devolucion where id={dev}") == "APROBADA", 20)
        compose("stop", "artemis")
    finally:
        modo_mp("normal")
        compose("start", "artemis")

    # El mensaje no se perdio con el broker apagado: al volver se reentrega y el reembolso sale una sola vez
    assert esperar(lambda: sql(f"select estado from devolucion where id={dev}") == "REEMBOLSADA", 120, 2)
    assert sql(f"select stock_repuesto, resolucion_avisada from devolucion where id={dev}") == "1\t1"


def _en_dlq():
    r = compose("exec", "-T", "artemis", "/var/lib/artemis-instance/bin/artemis", "queue", "stat", "--silent",
                "--url", "tcp://localhost:61616", "--queueName", "DLQ.jms.topic.topico.devoluciones", "--maxColumnSize", "-1")
    for linea in r.stdout.splitlines():
        celdas = [c.strip() for c in linea.strip().strip("|").split("|")]
        if celdas and celdas[0] == "DLQ.jms.topic.topico.devoluciones":
            return int(celdas[3])
    return 0


def test_el_reembolso_que_falla_diez_veces_va_a_la_dlq_y_se_puede_reprocesar(abrir):
    carlos = abrir("carlos@mail.com")
    comprar(carlos, 2)
    carlos.click("#pagar")
    carlos.wait_for_load_state()
    codigo = pedir_devolucion(carlos, ultima_venta(2)[0], "NO_COMPATIBLE", "no entra en el cuadro")
    dev = int(codigo[4:])
    en_dlq_antes = _en_dlq()

    mod = abrir("mod@mail.com")
    modo_mp("error")
    try:
        _aprobar(mod, codigo)
        # 10 intentos cada 10 s y despues la DLQ; la devolucion queda aprobada, sin reembolso
        assert esperar(lambda: _en_dlq() == en_dlq_antes + 1, 180, 5)
        assert sql(f"select estado from devolucion where id={dev}") == "APROBADA"
        assert "AMQ154004" in compose("logs", "--since", "5m", "app").stdout
    finally:
        modo_mp("normal")

    script = pathlib.Path(__file__).resolve().parent.parent / "demo" / "reprocesar-dlq.sh"
    subprocess.run([str(script)], check=True, capture_output=True, text=True)
    assert esperar(lambda: sql(f"select estado from devolucion where id={dev}") == "REEMBOLSADA", 60, 2)
    assert sql(f"select stock_repuesto, resolucion_avisada from devolucion where id={dev}") == "1\t1"
