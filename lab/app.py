"""Laboratorio de pruebas (fases 1 a 3): Escenario, Prueba de carga, Experimento, Historial y Demo. Se arranca con lab/start.sh.

La página solo dibuja; la lógica está en scenarios.py (generar datos), runner.py (lanzar y detener la prueba) y
results.py (tabla de resultados); las pestañas Experimento, Historial y Demo están en experiment_tab.py, history_tab.py y
demo_tab.py (dibujo) y experiments.py, history.py y demo.py (lógica).
Todo lo que no es dibujo se prueba sin la página (lab/tests/).
"""

import sys
from pathlib import Path

import pandas as pd
import streamlit as st

sys.path.insert(0, str(Path(__file__).resolve().parent))   # para importar los módulos hermanos

import demo  # noqa: E402
import demo_tab  # noqa: E402
import experiment_tab  # noqa: E402
import experiments  # noqa: E402
import history_tab  # noqa: E402
import paths  # noqa: E402
import results  # noqa: E402
import runner  # noqa: E402
import scenarios  # noqa: E402

st.set_page_config(page_title="Laboratorio de pruebas", page_icon=":material/science:", layout="wide")

STATUS_TEXT = {"running": "En marcha", "finished": "Terminada", "stopped": "Detenida por ti",
               "failed": "Falló", "interrupted": "Interrumpida (el laboratorio se reinició)"}


def number(n):
    return f"{n:,}".replace(",", ".")


# ------------------------------------------------------------------------------------------------ cabecera

st.title("Laboratorio de pruebas")
st.warning(
    "**Las cifras de aquí NO son las oficiales.** El laboratorio (la página, Grafana, cAdvisor y el panel de k6) "
    "gasta CPU en la misma máquina que la prueba. Úselo para **explorar y demostrar**; las cifras que se publican "
    "se miden con `bench/run-pico.sh` sin observadores (ver `bench/README.md`).",
    icon=":material/warning:")
st.caption(
    "Seguridad: este laboratorio tiene acceso al Docker de su máquina (equivale a control total de ella). Úselo solo "
    "en su equipo de desarrollo, abierto en http://127.0.0.1:8090, y nunca lo despliegue en un servidor.")

tab_scenario, tab_load, tab_experiment, tab_history, tab_demo = st.tabs(
    ["1. Escenario", "2. Prueba de carga", "3. Experimento", "4. Historial", "5. Demo"])


# ------------------------------------------------------------------------------------------------ pestaña Escenario

def show_preview(info):
    s = info.summary
    st.subheader(f"Vista previa: {info.id}")
    c = st.columns(5)
    c[0].metric("Asignaturas", number(s["courses"]), help="Materias distintas del catálogo (sin contar las 7 del peor caso).")
    c[1].metric("Grupos", number(s["sections"]), help="Cada asignatura tiene varios grupos (horarios) entre los que elegir.")
    c[2].metric("Estudiantes", number(s["students"]))
    c[3].metric("Grupos llenos al inicio", f"{s['full_share']:.1%}".replace(".", ","),
                help="Grupos sin cupo desde el primer segundo: obligan al motor a buscar alternativas.")
    c[4].metric("Pasan el tope de créditos", f"{s['over_credit_cap']:.2%}".replace(".", ","),
                help="Estudiantes cuyas materias suman más créditos que el tope: el motor los rechaza con 422.")
    left, right = st.columns(2)
    with left:
        st.markdown("**Estudiantes por semestre**")
        frame = pd.DataFrame({"Semestre": [str(k) for k in s["students_per_semester"]],
                              "Estudiantes": list(s["students_per_semester"].values())}).set_index("Semestre")
        st.bar_chart(frame, height=260, sort=False)
    with right:
        st.markdown("**Materias por estudiante** (cuántos estudiantes piden 1, 2, 3... materias)")
        frame = pd.DataFrame({"Materias": [str(k) for k in s["courses_per_student"]],
                              "Estudiantes": list(s["courses_per_student"].values())}).set_index("Materias")
        st.bar_chart(frame, height=260, sort=False)
    real = s.get("real_plans")
    if real:
        st.info(f"Materias y créditos reales del ITM: `bench/itm/{real['source']}` (generado el {real['generated']}; "
                f"{real['validated']} de {real['total']} programas validados). Asignaturas compartidas entre programas: "
                f"{number(real['shared_courses'])}; propias de un programa: {number(real['specific_courses'])}. "
                f"Los grupos, horarios, cupos y estudiantes son sintéticos.")
    js = s.get("jornada_sede")
    if js:
        c = js["candidates"]
        st.info(f"Con jornada y sede: {js['filtered_requests']:.0%} de las solicitudes filtran "
                f"({js['requests']['shifts']:.0%} por jornada, {js['requests']['allowed']:.0%} por franjas permitidas). "
                f"Candidatos por solicitud de /combinations: media {c['mean']:.0f} (p50 {c['p50']}, p99 {c['p99']}); "
                f"sin filtros serían {c['mean_unfiltered']:.0f} de media.")
    with st.expander("Configuración usada y resumen del generador"):
        st.json(info.config)
        st.code((info.path / "scenario.txt").read_text(), language="text")
        st.caption(f"Los datos están en `{info.path}`.")


with tab_scenario:
    st.markdown(
        "Un **escenario** es el conjunto de datos de la prueba: el catálogo (asignaturas y grupos) y los estudiantes "
        "que piden horarios. Configúrelo, pulse **Generar** y revise la vista previa. Con la misma configuración y la "
        "misma semilla siempre sale exactamente lo mismo.")
    left, right = st.columns([1, 1])
    with left:
        name = st.text_input("Nombre (opcional)", placeholder="ej. semestres-bajos",
                             help="Solo para reconocer el escenario en la lista; se añade a su identificador.")
        real_plans = st.checkbox(
            "Usar materias y créditos reales del ITM (bench/itm/planes.json)", key="real_plans",
            help="Las asignaturas y sus créditos salen de las mallas curriculares publicadas por el ITM (36 de 37 "
                 "programas validados; los que comparten malla cuentan una vez, 31 en total). Los grupos, horarios, "
                 "cupos y estudiantes siguen siendo sintéticos. «Programas» elige los primeros N en orden alfabético y "
                 "«Semestres» limita los niveles (máximo 10). El tope de créditos sube solo si algún nivel o el peor "
                 "caso lo necesita.")
        jornada_sede = st.checkbox(
            "Con jornada y sede (más realista)", key="jornada_sede", disabled=not real_plans,
            help="Cada grupo lleva jornada (mañana, tarde o noche) y sede (Fraternidad, Robledo, Castilla, Prado), con "
                 "horarios dentro de su jornada, y cada estudiante pide solo lo de su jornada y su sede (70 % con "
                 "jornada y sede, 10 % con franjas permitidas, 20 % sin filtro). Así cada estudiante ve unas decenas de "
                 "grupos y no los ~100 de una materia compartida. Sin esta casilla queda el escenario «de estrés» de "
                 "siempre. Solo con materias reales.")
        programs = st.number_input(
            "Programas", 1, scenarios.MAX_PROGRAMS, scenarios.gen.PROGRAMS, step=1,
            help="Carreras de la institución (Ingeniería, Derecho...). Más programas = más asignaturas y más grupos.")
        semesters = st.number_input(
            "Semestres", 1, scenarios.MAX_SEMESTERS, scenarios.gen.SEMESTERS, step=1,
            help="Cuántos semestres tiene cada carrera. Cada programa ofrece de 5 a 6 asignaturas por semestre.")
        st.markdown("**Estudiantes por semestre**", help="Edite los números de la tabla: el total es la suma. "
                    "Un semestre con 0 no tiene estudiantes. Al cambiar el número de semestres la tabla se reinicia.")
        table = st.data_editor(
            pd.DataFrame({"Semestre": list(range(1, int(semesters) + 1)),
                          "Estudiantes": [int(v) for v in scenarios.default_semester_counts(int(semesters)).values()]}),
            key=f"semester_table_{int(semesters)}", hide_index=True, disabled=["Semestre"], use_container_width=True,
            column_config={"Estudiantes": st.column_config.NumberColumn(min_value=0, max_value=scenarios.MAX_STUDENTS,
                                                                        step=1)})
        counts = {int(r.Semestre): int(r.Estudiantes) for r in table.itertuples() if pd.notna(r.Estudiantes)}
        st.caption(f"Total: **{number(sum(counts.values()))}** estudiantes (el escenario ITM tiene 29.755).")
    with right:
        avoid = st.slider("Estudiantes con preferencias «evitar» (%)", 0, 100, 35,
                          help="Cuántas solicitudes llevan horarios que el estudiante quiere evitar (madrugada, noche, "
                               "sábado...). Con más preferencias el motor tiene que descartar más combinaciones.")
        regular = st.slider("Estudiantes regulares (%)", 0, 100, 74,
                            help="Estudiantes que cursan exactamente las materias de su semestre. El resto mezcla "
                                 "semestres cercanos o repite materias.")
        full = st.slider("Grupos llenos al inicio (%)", 0, 100, 10,
                         help="Porcentaje de grupos sin cupo desde el principio. Más grupos llenos = más trabajo para "
                              "buscar alternativas.")
        capacities = st.text_input("Cupos posibles de un grupo", "30,35,40,45",
                                   help="Lista separada por comas. A cada grupo se le asigna uno al azar. "
                                        "Con cupos pequeños los grupos se llenan antes durante la ráfaga.")
        max_credits = st.number_input("Tope de créditos por estudiante", 1, 60, 28, step=1,
                                      help="Máximo de créditos que puede matricular un estudiante. El motor rechaza "
                                           "(422) a quien lo supere. 28 es alto a propósito: la prueba mide la búsqueda.")
        seed = st.number_input("Semilla", 0, 2**31 - 1, 2026, step=1,
                               help="Número que fija el «azar» de la generación: misma semilla y mismos valores = mismos datos.")
    config = scenarios.ScenarioConfig(
        name=name, programs=int(programs), semesters=int(semesters), students_per_semester=counts,
        avoid_share=avoid / 100, regular_share=regular / 100, max_credits=int(max_credits), seed=int(seed),
        capacities=capacities, full_share=full / 100, real_plans=bool(real_plans),
        jornada_sede=bool(jornada_sede and real_plans))
    problems = scenarios.validate(config)
    for problem in problems:
        st.error(problem)
    if st.button("Generar escenario", type="primary", disabled=bool(problems)):
        try:
            with st.spinner("Generando..."):
                info = scenarios.generate(config)
            st.session_state["preview_id"] = info.id
            st.success(f"Escenario {info.id} generado. Ya puede usarlo en la pestaña «Prueba de carga».")
        except ValueError as error:
            st.error(str(error))

    existing = scenarios.list_scenarios()
    if existing:
        ids = [s.id for s in existing]
        wanted = st.session_state.get("preview_id")
        chosen = st.selectbox("Escenarios generados", ids, index=ids.index(wanted) if wanted in ids else 0,
                              help="Elija uno para ver su vista previa.")
        show_preview(next(s for s in existing if s.id == chosen))
    else:
        st.info("Aún no hay escenarios generados. Sin generar ninguno, la prueba de carga usa el escenario ITM por defecto.")


# ------------------------------------------------------------------------------------------------ pestaña Prueba de carga

@st.fragment(run_every=2)
def live_panel(run_id):
    """Estado y registro en vivo; se repinta solo cada 2 s. Al terminar la corrida, repinta toda la página."""
    run = runner.refresh(run_id)
    if run["status"] != "running":
        st.rerun()
    step = runner.current_step(run_id)
    total = len(run["config"]["steps"])
    st.markdown(f"**En marcha** desde {run['started_at']}"
                + (f" — paso {step[2]} de {total}: {step[0]} réplica(s), pico de {number(step[1])} solicitudes/s" if step
                   else " — preparando (compilando y levantando el motor)"))
    st.code(runner.tail_log(run_id, 25) or "(sin salida todavía)", language="text", height=360)


def show_live(run):
    live_panel(run["id"])
    if st.button("Detener la prueba", icon=":material/stop_circle:",
                 help="Envía Ctrl+C al script: apaga los contenedores de la prueba y termina."):
        with st.spinner("Deteniendo y apagando los contenedores..."):
            stopped, left = runner.stop(run["id"])
        st.session_state["stop_message"] = (
            "Prueba detenida. No quedan contenedores de la prueba." if not left
            else f"Prueba detenida, pero quedan contenedores: {', '.join(left)}. Bórrelos con docker rm -f.")
        st.rerun()
    observe, dash = run["config"]["observe"], run["config"]["k6_dashboard"]
    st.markdown("#### Para seguirla en vivo")
    cols = st.columns(2)
    if observe:
        cols[0].link_button("Abrir Grafana en otra pestaña", runner.grafana_url(kiosk=False), icon=":material/monitoring:")
    if dash:
        cols[1].link_button("Abrir el panel de k6", runner.k6_panel_url(), icon=":material/speed:")
    if observe:
        st.markdown(
            "**Grafana aquí mismo** (tablero «Motor de horarios», se refresca cada 5 s). La primera vez le pedirá "
            "usuario y contraseña **dentro del recuadro**: usuario `admin` y la contraseña de abajo. Grafana se apaga y "
            "se vuelve a encender en cada paso: entre un paso y otro el recuadro puede quedar vacío unos segundos.")
        password = runner.grafana_password()
        with st.expander("Contraseña de Grafana"):
            st.code(password or "No hay deploy/.env: run-pico.sh creó una contraseña solo para esta corrida; "
                    "búsquela en el registro (línea «Sin deploy/.env»).", language="text")
        st.iframe(runner.grafana_url(), height=720)
        st.caption("Si el recuadro no muestra el tablero (Grafana aún arrancando, o abrió esta página como «localhost» "
                   "en lugar de 127.0.0.1, lo que impide compartir la sesión), use el botón de arriba.")
    if dash:
        st.caption("El panel de k6 solo existe mientras k6 está generando carga (unos segundos después de empezar cada "
                   "paso). Si lo abre antes, recargue.")


def show_results(run):
    cfg = run["config"]
    hold = cfg["hold"]
    folder = Path(run["folder"])
    status = STATUS_TEXT.get(run["status"], run["status"])
    st.subheader(f"Corrida {run['id']}: {status}")
    scenario = cfg["scenario_id"] or "ITM por defecto"
    st.caption(f"Escenario: {scenario} — pasos: {', '.join(f'{r} réplica(s) a {number(t)}/s' for r, t in cfg['steps'])} — "
               f"rampa {cfg['ramp']} s, meseta {hold} s, descenso {cfg['down']} s — "
               f"ráfaga de cupos: {'sí' if cfg['storm'] else 'no'} — {run['started_at']}")
    rows = results.step_results(folder, runner.PREFIX, hold)
    if rows:
        st.markdown("**Resultados por paso** (se miden en la meseta, no en la rampa ni el descenso)")
        frame = pd.DataFrame(rows)
        frame["Cumple E2"] = frame["Cumple E2"].map({True: "sí", False: "no"})
        st.dataframe(frame.drop(columns=["reporte_k6"]), hide_index=True, use_container_width=True,
                     column_config={c: st.column_config.NumberColumn(format="%.1f") for c in ("p50 (ms)", "p95 (ms)", "p99 (ms)")})
        st.caption("p50 y p99: la mitad y el 99 % de las respuestas tardaron menos que eso. «Cumple E2» = p99 por debajo "
                   "de 200 ms, menos de 0,1 % de errores y ninguna solicitud descartada. Recuerde: cifras del laboratorio, "
                   "no oficiales.")
        for row in rows:
            if row["reporte_k6"]:
                file = Path(row["reporte_k6"])
                st.download_button(f"Reporte HTML de k6 — {row['Réplicas']} réplica(s), {number(row['Tasa pico (sol/s)'])}/s",
                                   file.read_bytes(), file_name=file.name, mime="text/html", key=f"dl_{run['id']}_{file.name}")
        st.caption(f"Los archivos están en `{folder}` (dentro del repositorio, ignorados por git).")
        with st.expander("Informe completo (el mismo de bench/report_pico.py)"):
            st.markdown(results.report_markdown(folder, runner.PREFIX, hold))
    elif run["status"] in ("finished", "stopped", "failed", "interrupted"):
        st.info("Esta corrida no dejó resultados (por ejemplo, la detuvo antes de que terminara el primer paso).")
    with st.expander("Registro completo"):
        log = folder / "log.txt"
        st.code(runner._ANSI.sub("", log.read_text(errors="replace")) if log.exists() else "", language="text", height=400)


with tab_load:
    active = runner.active_run()
    if message := st.session_state.pop("stop_message", None):
        st.success(message)

    if not active and (experiment_running := experiments.active_run()):
        st.warning(f"Hay un experimento en marcha ({experiment_running['id']}): comparte la CPU con la prueba de carga y "
                   "la falsearía. Espere a que termine o deténgalo en la pestaña «3. Experimento».")
    if not active and (demo_blocked := demo.blocking_for_tests()):
        st.warning(demo_blocked)
    if active:
        st.info("Hay una prueba en marcha. Solo puede haber una a la vez.")
        show_live(active)
    else:
        st.markdown("Aquí se lanza la prueba de carga de `bench/run-pico.sh` sobre un escenario y se sigue en vivo.")
        all_scenarios = scenarios.list_scenarios()
        options = [""] + [s.id for s in all_scenarios]
        labels = {"": "Escenario ITM por defecto (29.755 estudiantes; se regenera con la semilla fija)",
                  **{s.id: s.label for s in all_scenarios}}
        scenario_id = st.selectbox("Escenario", options, format_func=labels.get,
                                   help="Los datos que usará la prueba. Genere los suyos en la pestaña «Escenario».")
        st.markdown("**Pasos** (cada uno levanta todo de cero y mide una carga)", help=(
            "Cada fila es una prueba completa. «Réplicas»: copias del motor repartidas por un balanceador (1 o 3). "
            "«Tasa pico»: solicitudes por segundo que se alcanzan en la meseta. Súbala poco a poco: tasas altas "
            "saturan su máquina."))
        steps_table = st.data_editor(
            pd.DataFrame({"Réplicas": [1], "Tasa pico (solicitudes/s)": [1000]}), num_rows="dynamic", hide_index=True,
            key="steps_table", use_container_width=True,
            column_config={"Réplicas": st.column_config.SelectboxColumn(options=list(runner.REPLICAS_ALLOWED), required=True),
                           "Tasa pico (solicitudes/s)": st.column_config.NumberColumn(
                               min_value=1, max_value=runner.MAX_RATE, step=100, required=True)})
        steps = [(int(r.Réplicas), int(r[2])) for r in steps_table.itertuples()
                 if pd.notna(r.Réplicas) and pd.notna(r[2])]
        c = st.columns(4)
        ramp = c[0].number_input("Rampa (s)", 1, 600, 20, help="Segundos que tarda la carga en subir de 0 a la tasa pico.")
        hold = c[1].number_input("Meseta (s)", 5, 1800, 60,
                                 help="Segundos que se mantiene la tasa pico. Aquí se miden las cifras.")
        down = c[2].number_input("Descenso (s)", 0, 600, 10, help="Segundos que tarda la carga en bajar a 0.")
        alt = c[3].slider("Solicitudes /alternatives (%)", 0, 100, 20,
                          help="El resto son /combinations (calcular horarios). /alternatives pide reemplazos para un grupo lleno.")
        c = st.columns(3)
        storm = c[0].checkbox("Ráfaga de cupos", True, help=(
            "Durante la meseta se van llenando grupos populares (10 por segundo) para ver cómo reacciona el motor. "
            "Con menos grupos que ráfaga, se agotan antes."))
        observe = c[1].checkbox("Grafana (tablero en vivo)", True,
                                help="Levanta Prometheus, Grafana y cAdvisor para ver el motor por dentro. Consume CPU.")
        dashboard = c[2].checkbox("Panel y reporte de k6", True,
                                  help="Panel web de lo que mide k6 y, al final, un reporte HTML. Consume algo de CPU.")
        advanced = {}
        with st.expander("Avanzado: núcleos y límites"):
            st.caption("Una variable por línea, como `ENGINE1_CPUS=4,6`. Permitidas: " + ", ".join(runner.ADVANCED_ENV)
                       + ". Útil si su máquina tiene menos de 16 hilos (ver bench/README.md, «Ajustar los núcleos a su máquina»).")
            raw = st.text_area("Variables", "", label_visibility="collapsed")
            for line in raw.splitlines():
                if "=" in line:
                    key, value = line.split("=", 1)
                    advanced[key.strip()] = value.strip()
        run_config = runner.RunConfig(scenario_id=scenario_id, steps=steps, ramp=int(ramp), hold=int(hold), down=int(down),
                                      alt_share=alt / 100, storm=storm, observe=observe, k6_dashboard=dashboard,
                                      advanced=advanced)
        problems = runner.validate(run_config)
        for problem in problems:
            st.error(problem)
        if warning := runner.cpu_warning():
            st.warning(warning)
        if not problems:
            minutes = runner.estimate_seconds(run_config) / 60
            st.caption(f"Duración aproximada: {minutes:.0f} minutos (cada paso tarda en arrancar y calentar el motor). "
                       "La primera vez, además, se compila el simulador.")
        if st.button("Arrancar la prueba", type="primary", disabled=bool(problems), icon=":material/play_arrow:"):
            checks = runner.preflight(run_config)
            failed = [m for ok, m in checks if not ok]
            if failed:
                for message in failed:
                    st.error(message)
            else:
                try:
                    runner.start(run_config)
                    st.rerun()
                except ValueError as error:
                    st.error(str(error))

        finished = runner.list_runs()
        if finished:
            st.divider()
            ids = [r["id"] for r in finished]
            picked = st.selectbox("Resultados de la corrida", ids, help="Las corridas anteriores se conservan en disco.")
            show_results(next(r for r in finished if r["id"] == picked))


# ------------------------------------------------------------------------------------------------ pestaña Experimento

with tab_experiment:
    experiment_tab.render()


# ------------------------------------------------------------------------------------------------ pestañas Historial y Demo

with tab_history:
    history_tab.render()

with tab_demo:
    demo_tab.render()
