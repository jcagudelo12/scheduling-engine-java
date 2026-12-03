"""Pestaña «3. Experimento»: lo único que hace es dibujar. La lógica está en experiments.py (se prueba sin la página)."""

import pandas as pd
import streamlit as st

import experiments

VARIANT_WARNING = "VARIANTE — no son resultados de la tesis"
TIME_MODE_LABELS = {
    "zero": "zero — reproducible (recomendado aquí)",
    "measured": "measured — tiempo real del solver (como la tesis)",
}


def num(value, decimals=2):
    if value is None or value != value:
        return "—"
    return f"{value:,.{decimals}f}".replace(",", "X").replace(".", ",").replace("X", ".")


def run_label(run):
    cfg = run["config"]
    mark = " — VARIANTE" if run["variant"] else ""
    return f"{run['id']} — {experiments.STATUS_TEXT.get(run['status'], run['status'])} — {cfg['profiles']} perfiles{mark}"


def fmt_eta(seconds):
    if seconds is None:
        return "calculando..."
    seconds = int(seconds)
    return f"{seconds // 60} min {seconds % 60} s" if seconds >= 60 else f"{seconds} s"


# ------------------------------------------------------------------------------------------------ ayudas

def glossary():
    with st.expander("¿Qué significa cada cosa? (A, B, T_total, R_total...)"):
        st.markdown(
            "- **Experimento de la tesis.** Se simula un grupo de estudiantes matriculándose y se compara **cómo les va** "
            "con dos formas de matricular, **con los mismos estudiantes, los mismos grupos y los mismos cupos**.\n"
            "- **Flujo A (reactivo).** El estudiante prueba grupos a mano: elige uno, lo envía y, si choca con otro o ya "
            "no hay cupo, la plataforma lo rechaza y tiene que volver a intentar. Así matricula hoy la mayoría.\n"
            "- **Flujo B (asistido).** Antes de enviar nada, el estudiante le pide al **motor de horarios** combinaciones "
            "que ya no se traslapan y que tienen cupo, y elige entre ellas.\n"
            "- **T_total.** Segundos que tarda un estudiante, desde que empieza hasta que confirma su matrícula. "
            "Menos es mejor.\n"
            "- **R_traslape.** Rechazos porque dos grupos se cruzan en el horario. En B debe ser **0** (el motor no "
            "propone cruces): es una condición de diseño que el análisis comprueba.\n"
            "- **R_cupo.** Rechazos porque el grupo se llenó mientras el estudiante decidía.\n"
            "- **R_total.** R_traslape + R_cupo: todos los rechazos de un estudiante. Menos es mejor.\n"
            "- **Semilla.** Número que fija el «azar» de la simulación: la misma semilla y la misma configuración dan "
            "los mismos estudiantes y los mismos resultados (en modo `zero`).\n"
            "- **Modo de tiempo.** Cuánto cuenta el tiempo que tarda el motor en buscar combinaciones. `zero`: no cuenta "
            "(el motor «responde al instante» en el reloj simulado); los resultados son idénticos cada vez y no dependen de su "
            "máquina. `measured`: se suma el tiempo real que tardó el solver en su ordenador; es lo que usa la tesis, "
            "pero el resultado cambia un poco de una corrida a otra y de una máquina a otra.\n"
            "- **Variante.** Cambiar a propósito algo del escenario para preguntar «¿y si...?». Aquí: la distribución de "
            "semestres. Una corrida con variante **no es un resultado de la tesis** y siempre se marca así.")


# ------------------------------------------------------------------------------------------------ formulario

def semester_variant_section():
    """Devuelve la lista de 10 pesos si la variante está activada, o None."""
    with st.expander("Variante: distribución de semestres (opcional)"):
        st.markdown(
            "Por defecto, los estudiantes se reparten en semestres como en la **consulta real del ITM** (la de la tesis): "
            "mucha gente en 7.º semestre o más y menos en los primeros. Aquí puede cambiar ese reparto para ver «¿y si "
            "hubiera muchos más estudiantes de primeros semestres?». **Esa corrida queda marcada como VARIANTE** y no cuenta "
            "como resultado de la tesis.")
        enabled = st.toggle("Usar una distribución de semestres propia", False, key="exp_variant",
                            help="Desactivado = la distribución calibrada de la tesis (no cambia nada).")
        calibrated = experiments.calibrated_semester_weights(st.session_state.get("exp_base", "calibrated.json"))
        if not enabled:
            st.caption("Desactivado: se usa la distribución calibrada (la de la tesis). Actívelo para editarla.")
            return None
        st.markdown("Edite la columna **Peso de la variante**: son pesos relativos (no tienen que sumar 100; un semestre "
                    "con 0 no tendrá estudiantes). Viene precargada con la distribución calibrada.",
                    help="Un estudiante cae en el semestre s con probabilidad peso(s) / suma de los pesos.")
        table = st.data_editor(
            pd.DataFrame({"Semestre": list(range(1, experiments.SEMESTERS + 1)),
                          "Calibrada (%)": [round(v, 2) for v in calibrated],
                          "Peso de la variante": [round(v, 2) for v in calibrated]}),
            key="exp_variant_table", hide_index=True, disabled=["Semestre", "Calibrada (%)"], use_container_width=True,
            column_config={"Peso de la variante": st.column_config.NumberColumn(min_value=0.0, step=1.0, format="%.2f")})
        weights = [float(v) if pd.notna(v) else None for v in table["Peso de la variante"]]
        total = sum(v for v in weights if v is not None)
        if total > 0 and all(v is not None and v >= 0 for v in weights):
            st.markdown("**Calibrada frente a variante** (% de estudiantes por semestre)")
            st.bar_chart(pd.DataFrame({"Calibrada (tesis)": calibrated,
                                       "Variante": [100.0 * v / total for v in weights]},
                                      index=pd.Index([str(s) for s in range(1, experiments.SEMESTERS + 1)], name="Semestre")),
                         height=260, sort=False)
        return weights


def form():
    st.markdown("Configure el experimento, pulse **Lanzar** y siga el avance. Con la configuración por defecto "
                "(`calibrated.json`, semilla 42, 500 perfiles, modo `measured`) se reproduce el experimento de la tesis.")
    glossary()
    bases = experiments.list_base_configs()
    left, right = st.columns(2)
    with left:
        base = st.selectbox("Configuración base", bases, index=bases.index("calibrated.json") if "calibrated.json" in bases else 0,
                            key="exp_base",
                            help="Archivo de simulation/experiments/ con todos los parámetros del simulador. «calibrated.json» "
                                 "es el de la tesis (tiempos y comportamiento ajustados a la consulta); «base.json» usa los "
                                 "valores supuestos sin calibrar.")
        profiles = st.number_input("Perfiles (estudiantes simulados)", 1, experiments.MAX_PROFILES, 500, step=50,
                                   help="Cuántos estudiantes sintéticos se simulan; cada uno matricula en A y en B. "
                                        "La tesis usa 500. Más perfiles = resultados más estables, pero tarda más.")
        seed = st.number_input("Semilla", 0, experiments.MAX_SEED, 42, step=1,
                               help="Fija el azar: misma semilla y misma configuración = mismos estudiantes. La tesis usa 42.")
    with right:
        time_mode = st.radio("Modo de tiempo", list(TIME_MODE_LABELS), format_func=TIME_MODE_LABELS.get, index=0,
                             help="zero: el tiempo de búsqueda del motor no cuenta; reproducible bit a bit. measured: se suma "
                                  "el tiempo real del solver; es lo que usa la tesis, pero varía un poco entre corridas y "
                                  "máquinas, y la CPU ocupada (la página, otras pruebas) lo altera.")
        if time_mode == "measured":
            st.caption("measured usa el reloj real de esta máquina: el resultado no será idéntico entre corridas, y "
                       "esta página también gasta CPU. Para comparar con la tesis sirve como referencia, no como cifra oficial.")
        analyze = st.checkbox("Análisis estadístico", True,
                              help="Al terminar calcula las pruebas de la tesis (normalidad, Wilcoxon o t de Student, "
                                   "intervalos de confianza, potencia) y escribe analysis.md y analysis.json.")
    weights = semester_variant_section()
    config = experiments.ExperimentRunConfig(base=base, profiles=int(profiles), seed=int(seed), time_mode=time_mode,
                                             analyze=analyze, semester_weights=weights)
    problems = experiments.validate(config)
    for problem in problems:
        st.error(problem)
    if experiments.is_variant(config):
        st.warning(f"{VARIANT_WARNING}: la distribución de semestres está modificada.", icon=":material/science:")
    blocked = experiments.blocking_reason()
    if blocked:
        st.warning(blocked)
    if st.button("Lanzar el experimento", type="primary", disabled=bool(problems) or bool(blocked),
                 icon=":material/play_arrow:"):
        try:
            run = experiments.start(config)
            st.session_state["exp_selected"] = run["id"]
            st.rerun()
        except ValueError as error:
            st.error(str(error))


# ------------------------------------------------------------------------------------------------ en vivo

@st.fragment(run_every=2)
def live_panel(run_id):
    run = experiments.refresh(run_id)
    if run["status"] != "running":
        st.rerun()
    p = experiments.progress(run_id)
    phase_text = {"compilando": "compilando el simulador (solo la primera vez o si cambió el código)",
                  "preparando": "preparando la oferta y los estudiantes",
                  "simulando": "simulando", "analizando": "calculando el análisis estadístico"}[p["phase"]]
    st.markdown(f"**En marcha** desde {run['started_at']} — {phase_text}")
    if p["total"]:
        condition = "A (reactivo)" if p["condition"] == "A" else "B (asistido)"
        st.progress(p["fraction"], text=f"Condición {condition}: {p['done']} de {p['total']} estudiantes-corridas "
                                        f"({p['fraction'] * 100:.0f} %) — tiempo restante estimado: {fmt_eta(p['eta_seconds'])}")
    else:
        st.progress(0.0, text="Preparando...")
    st.caption("Cada estudiante se simula dos veces: primero todos en A y luego todos en B. El tiempo restante es una "
               "estimación y puede variar (B suele tardar más que A).")
    st.code(experiments.tail_log(run_id) or "(sin salida todavía)", language="text", height=300)


def show_live(run):
    live_panel(run["id"])
    if st.button("Detener el experimento", icon=":material/stop_circle:",
                 help="Detiene la simulación y borra lo que haya quedado a medias. El registro y la configuración se conservan."):
        with st.spinner("Deteniendo..."):
            _, left = experiments.stop(run["id"])
        st.session_state["exp_message"] = (
            "Experimento detenido. No quedan procesos de la corrida." if not left
            else f"Experimento detenido, pero quedan procesos vivos: {left}.")
        st.rerun()


# ------------------------------------------------------------------------------------------------ resultados

def show_summary(frame):
    summary = experiments.summarize(frame)
    st.markdown("**Resumen por condición y diferencia A − B** (A = reactivo, B = asistido)")
    table = pd.DataFrame(experiments.summary_table(summary))
    st.dataframe(table, hide_index=True, use_container_width=True,
                 column_config={c: st.column_config.NumberColumn(format="%.2f") for c in table.columns if c != "Métrica"})
    st.caption("A − B positivo en T_total o en los rechazos significa que **B es mejor** (tarda menos / se rechaza menos). "
               "«% con R_total > 0» es el porcentaje de estudiantes a los que le rechazaron al menos una vez.")
    return summary


def show_charts(frame):
    left, right = st.columns(2)
    with left:
        st.markdown("**Distribución de T_total** (cuántos estudiantes tardan cada intervalo de segundos)")
        st.bar_chart(experiments.histogram(frame, "t_total_s"), height=280, stack=False, sort=False)
    with right:
        st.markdown("**Distribución de R_total** (cuántos estudiantes sufren 0, 1, 2... rechazos)")
        st.bar_chart(experiments.count_distribution(frame, "r_total"), height=280, stack=False, sort=False)
    left, right = st.columns(2)
    with left:
        st.markdown("**T_total medio por semestre** (segundos)")
        st.bar_chart(experiments.by_semester(frame, "t_total_s"), height=280, stack=False, sort=False)
    with right:
        st.markdown("**R_total medio por semestre**")
        st.bar_chart(experiments.by_semester(frame, "r_total"), height=280, stack=False, sort=False)


def show_analysis(folder, analyze_requested):
    analysis = experiments.load_analysis(folder)
    if analysis is None:
        if analyze_requested:
            st.info("El análisis estadístico no se generó para esta corrida.")
        else:
            st.caption("No se pidió el análisis estadístico (puede activarlo al lanzar).")
        return
    st.markdown("**Pruebas estadísticas**")
    for item in experiments.analysis_summary(analysis):
        icon = {True: ":material/check_circle:", False: ":material/info:", None: ":material/bar_chart:"}[item["ok"]]
        st.markdown(f"{icon} **{item['titulo']}**  \n{item['texto']}")
    md = experiments.analysis_markdown(folder)
    if md:
        with st.expander("Análisis completo (analysis.md)"):
            st.markdown(md)


def show_official_comparison(run, summary):
    official = experiments.official_summary()
    if official is None:
        return
    st.markdown("**Comparación con los resultados oficiales de la tesis** (`simulation/experiments/resultados/`)")
    table = pd.DataFrame(experiments.comparison_table(summary, official["summary"]))
    st.dataframe(table, hide_index=True, use_container_width=True,
                 column_config={c: st.column_config.NumberColumn(format="%.2f") for c in table.columns if c != "Métrica"})
    if experiments.same_setup_as_official(run, official):
        st.caption("Misma semilla, perfiles y modo de tiempo que los oficiales: los números deben parecerse mucho.")
    elif run["variant"]:
        st.caption("Esta corrida es una variante: es normal que difiera de los oficiales (eso es justo lo que se quiere ver).")
    else:
        st.caption(f"Los oficiales usan semilla {official['seed']}, {official['profiles']} perfiles y modo "
                   f"«{official['timeMode']}»: con otra semilla, otro número de perfiles u otro modo es normal que cambien.")


def show_results(run):
    cfg = run["config"]
    folder = experiments.out_folder(run["id"])
    st.subheader(f"Corrida {run['id']}: {experiments.STATUS_TEXT.get(run['status'], run['status'])}")
    if run["variant"]:
        weights = cfg["semester_weights"]
        st.error(f"**{VARIANT_WARNING}.** Esta corrida usa una distribución de semestres modificada; no se compara "
                 "con la tesis como si fuera igual.", icon=":material/science:")
    st.caption(f"Base: {cfg['base']} — {cfg['profiles']} perfiles — semilla {cfg['seed']} — modo de tiempo {cfg['time_mode']} — "
               f"análisis: {'sí' if cfg['analyze'] else 'no'} — {run['started_at']}")
    frame = experiments.load_results(folder)
    if frame is None:
        if run["status"] != "running":
            st.info("Esta corrida no dejó resultados (por ejemplo, la detuvo antes de que terminara, o falló: vea el registro).")
    else:
        if run.get("design_holds") is False:
            st.error("Falló la condición de diseño: hubo traslapes en B (debería ser 0). Vea el análisis.")
        summary = show_summary(frame)
        if run["variant"]:
            st.markdown("**Distribución de semestres de esta corrida** (lo que realmente salió en results.csv)")
            st.bar_chart(pd.DataFrame(
                {"Calibrada (tesis)": experiments.calibrated_semester_weights(cfg["base"]),
                 "Variante pedida": [100.0 * v / sum(weights) for v in weights],
                 "Observada": experiments.semester_counts(frame)},
                index=pd.Index([str(s) for s in range(1, experiments.SEMESTERS + 1)], name="Semestre")), height=240,
                stack=False, sort=False)
        show_charts(frame)
        show_analysis(folder, cfg["analyze"])
        show_official_comparison(run, summary)
        st.markdown("**Descargas**")
        cols = st.columns(4)
        key = run["id"]
        cols[0].download_button("results.csv", (folder / "results.csv").read_bytes(), file_name=f"results-{key}.csv",
                                mime="text/csv", key=f"dl_csv_{key}")
        if (folder / "analysis.md").exists():
            cols[1].download_button("analysis.md", (folder / "analysis.md").read_bytes(), file_name=f"analysis-{key}.md",
                                    key=f"dl_md_{key}")
        config_file = experiments.run_folder(run["id"]) / "config.json"
        cols[2].download_button("config usada (JSON)", config_file.read_bytes(), file_name=f"config-{key}.json",
                                mime="application/json", key=f"dl_cfg_{key}")
        if (folder / "metadata.json").exists():
            cols[3].download_button("metadata.json", (folder / "metadata.json").read_bytes(), file_name=f"metadata-{key}.json",
                                    mime="application/json", key=f"dl_meta_{key}")
        st.caption(f"Los archivos están en `{experiments.run_folder(run['id'])}` (dentro del repositorio, ignorados por git).")
    with st.expander("Registro completo"):
        st.code(experiments.read_log(run["id"]), language="text", height=300)


def runs_list():
    runs = experiments.list_runs()
    if not runs:
        return
    st.divider()
    st.markdown("**Corridas anteriores**")
    st.dataframe(pd.DataFrame([
        {"Corrida": r["id"], "Estado": experiments.STATUS_TEXT.get(r["status"], r["status"]),
         "Perfiles": r["config"]["profiles"], "Semilla": r["config"]["seed"], "Modo de tiempo": r["config"]["time_mode"],
         "Aviso": VARIANT_WARNING if r["variant"] else ""} for r in runs]), hide_index=True, use_container_width=True)
    ids = [r["id"] for r in runs]
    wanted = st.session_state.get("exp_selected")
    picked = st.selectbox("Ver los resultados de la corrida", ids, index=ids.index(wanted) if wanted in ids else 0,
                          format_func=lambda i: run_label(next(r for r in runs if r["id"] == i)),
                          help="Las corridas anteriores se conservan en disco.")
    show_results(next(r for r in runs if r["id"] == picked))


def render():
    if message := st.session_state.pop("exp_message", None):
        st.success(message)
    active = experiments.active_run()
    if active:
        st.info("Hay un experimento en marcha. Solo puede haber uno a la vez (ni una prueba de carga al mismo tiempo).")
        if active["variant"]:
            st.warning(f"{VARIANT_WARNING}.", icon=":material/science:")
        show_live(active)
    else:
        form()
    if not active:
        runs_list()
