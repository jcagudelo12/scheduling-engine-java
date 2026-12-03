"""Pestaña «5. Demo»: solo dibuja. La lógica (encender, apagar, estado de Docker, token) está en demo.py."""

import time

import streamlit as st

import demo

STATE_ICON = {"off": ":material/power_off:", "starting": ":material/hourglass_top:", "up": ":material/check_circle:",
              "error": ":material/error:"}


def show_status(info):
    text = f"**Estado de la demo: {info['text']}.** {info['detail']}"
    {"off": st.info, "starting": st.info, "up": st.success, "error": st.error}[info["state"]](text, icon=STATE_ICON[info["state"]])
    if info["state"] in ("up", "error") and info["containers"]:
        names = ", ".join(sorted(f"{c['service']} ({c['state']})" for c in info["containers"]))
        st.caption(f"Contenedores: {names}.")


# ------------------------------------------------------------------------------------------------ encender

@st.fragment(run_every=2)
def starting_panel(run_id):
    """Registro en vivo mientras el script enciende la demo. Al terminar, repinta toda la página."""
    run = demo.refresh(run_id)
    if run["status"] != "running":
        demo.invalidate_cache()
        st.rerun()
    st.markdown(f"Encendiendo desde {run['started_at']}. La primera vez tarda varios minutos (construye imágenes); "
                "las siguientes, menos de uno.")
    st.code(demo.tail_log(run_id, 25) or "(sin salida todavía)", language="text", height=340)


def start_section(info):
    reason = demo.blocking_for_demo()
    if reason:
        st.warning(reason)
    busy = demo.busy_ports() if not reason else {}
    for name, port in busy.items():
        st.error(f"El puerto {port} ({name}) ya está en uso en esta máquina: apague lo que lo usa (¿otro despliegue del "
                 "motor?) antes de encender la demo.")
    if st.button("Encender la demo", type="primary", icon=":material/play_arrow:", disabled=bool(reason or busy),
                 help="Prepara las llaves de desarrollo si faltan, levanta el motor con los contenedores de deploy/, "
                      "carga un catálogo de ejemplo y espera a que la página responda."):
        try:
            demo.start()
            st.rerun()
        except ValueError as error:
            st.error(str(error))
    run = info["run"]
    if info["state"] == "error" and run:
        with st.expander("Registro del último arranque", expanded=True):
            st.code(demo.tail_log(run["id"], 40) or "(vacío)", language="text", height=300)


# ------------------------------------------------------------------------------------------------ usar

def usage_section():
    st.link_button("Abrir el cliente web (/app/)", demo.URL, icon=":material/open_in_new:")
    st.caption("Se abre en otra pestaña y no dentro de esta página: el motor prohíbe a propósito que otras páginas lo "
               "incrusten (cabecera `frame-ancestors 'none'`, para que nadie lo pueda disfrazar).")
    st.markdown(
        "**Cómo usarla**\n"
        "1. Genere un token aquí abajo y **cópielo** (el botón de copiar está en la esquina del recuadro).\n"
        "2. Abra el cliente web y **pegue el token** en el campo de arriba.\n"
        "3. Marque franjas a evitar, pulse para calcular las combinaciones, elija una y pruebe las alternativas.\n"
        "4. Cuando termine, **apague la demo** (más abajo).")


def token_section():
    st.subheader("Token de prueba")
    st.caption("El motor pide un token firmado para saber **quién es el estudiante** y **qué asignaturas pidió**. "
               "En la vida real lo firma la institución; aquí lo firmamos con la llave de desarrollo.")
    catalog = demo.catalog_info()
    if catalog:
        students = list(catalog["students"])
        student = st.selectbox("Estudiante", students, index=students.index(demo.DEFAULT_STUDENT)
                               if demo.DEFAULT_STUDENT in students else 0, key="demo_student",
                               help="Los estudiantes del catálogo de demostración.")
        courses = st.multiselect("Asignaturas", catalog["courses"], default=catalog["students"][student],
                                 key=f"demo_courses_{student}", max_selections=demo.MAX_COURSES,
                                 help="Por defecto, las del estudiante en el catálogo de demostración.")
    else:
        student = st.text_input("Estudiante", demo.DEFAULT_STUDENT, key="demo_student_text",
                                help="Letras, números, punto, guion o guion bajo.")
        courses = demo.parse_courses(st.text_area(
            "Asignaturas (códigos separados por coma)", "", key="demo_courses_text",
            help="Mayúsculas, números y guiones, por ejemplo MEC07-1, MEC07-2. No encontré el catálogo de demostración."))
    problems = demo.validate_token_request(student, courses)
    for problem in problems:
        (st.caption if problem.startswith("Elija") else st.error)(problem)
    if st.button("Generar token", disabled=bool(problems), icon=":material/key:", key="demo_make_token"):
        try:
            with st.spinner("Firmando..."):
                token = demo.make_token(student, courses)
            st.session_state["demo_token"] = {"token": token, "student": student, "courses": courses, "at": time.time()}
        except (ValueError, RuntimeError) as error:
            st.session_state.pop("demo_token", None)
            st.error(str(error))
    made = st.session_state.get("demo_token")
    if made:
        minutes = demo.TOKEN_TTL // 60
        st.code(made["token"], language="text", wrap_lines=True)
        st.caption(f"Token de **desarrollo** para {made['student']} con {len(made['courses'])} asignatura(s); vale "
                   f"{minutes} minutos (el motor no acepta tokens más largos). Está firmado con una llave local que no sirve en ningún otro lugar: no lo comparta "
                   "ni lo pegue en sitios externos.")


# ------------------------------------------------------------------------------------------------ apagar

def stop_section(starting):
    st.subheader("Apagar la demo")
    if st.button("Cancelar y apagar" if starting else "Apagar la demo", icon=":material/stop_circle:", key="demo_stop",
                 help="Apaga los contenedores. Conserva el historial del catálogo (la próxima vez no hace falta recargarlo)."):
        with st.spinner("Apagando..."):
            ok, output = demo.stop()
        st.session_state["demo_message"] = ("Demo apagada. El historial del catálogo se conserva." if ok
                                            else f"No se pudo apagar bien: {output[-500:]}")
        st.rerun()
    with st.expander("Apagar y borrar también el historial (volúmenes)"):
        st.caption("Además de apagarla, borra el historial del catálogo que guarda el motor (volumen `nats-data` del "
                   "proyecto `sched-engine`). La próxima vez se carga de nuevo. Úselo solo si algo quedó raro.")
        sure = st.checkbox("Confirmo que quiero borrar también el historial (volúmenes)", False, key="demo_volumes_ok")
        if st.button("Apagar y borrar el historial", disabled=not sure, icon=":material/delete:", key="demo_stop_volumes"):
            with st.spinner("Apagando y borrando..."):
                ok, output = demo.stop(delete_volumes=True)
            st.session_state["demo_message"] = ("Demo apagada y historial borrado." if ok
                                                else f"No se pudo apagar bien: {output[-500:]}")
            st.rerun()


def render():
    if message := st.session_state.pop("demo_message", None):
        st.success(message)
    st.markdown("La **demo** es el cliente web del motor (`/app/`): una página sencilla para pedir combinaciones de "
                "horario y alternativas como lo haría un estudiante. Aquí se enciende con el despliegue **seguro** de "
                "`deploy/` (con token, TLS y varias réplicas), sin escribir comandos.")
    st.warning("Seguridad: la demo solo queda abierta en **127.0.0.1** (su propia máquina), usa llaves y contraseñas de "
               "**desarrollo** que se crean aquí y **nunca debe exponerse** a una red ni a internet. Mientras está "
               "encendida, las pruebas de carga y los experimentos no se pueden lanzar (gastan la misma CPU y "
               "falsearían las cifras).", icon=":material/lock:")
    info = demo.status()
    show_status(info)
    if info["state"] == "starting":
        starting_panel(info["run"]["id"])
        stop_section(starting=True)
    elif info["state"] == "up":
        usage_section()
        token_section()
        stop_section(starting=False)
    elif info["state"] == "error":
        start_section(info)
        stop_section(starting=False)
    else:
        start_section(info)
