"""Pestaña «4. Historial»: solo dibuja. La lógica (juntar corridas, alinear pasos, diferencias, notas, borrado) está en
history.py y se prueba sin la página."""

import streamlit as st

import history

NUM = st.column_config.NumberColumn(format="%.2f")


@st.cache_data(ttl=20, show_spinner=False)
def cached_table(entries):
    return history.history_table(entries)


@st.cache_data(ttl=60, show_spinner=False)
def cached_baseline():
    return history.official_load_baseline()


def entry_label(entry):
    mark = " — VARIANTE" if entry["variant"] else ""
    note = f" — {entry['note']}" if entry["note"] else ""
    return (f"{history.KIND_TEXT[entry['kind']]} {entry['id']} — {history.status_text(entry['status'])}{mark}{note}")


def pick_runs(entries, key, label):
    """Selector de 2 a 5 corridas; devuelve la lista elegida o None si aún no se puede comparar."""
    by_id = {e["id"]: e for e in entries}
    chosen = st.multiselect(label, list(by_id), format_func=lambda i: entry_label(by_id[i]), key=key,
                            max_selections=history.MAX_COMPARE,
                            help=f"De {history.MIN_COMPARE} a {history.MAX_COMPARE} corridas terminadas.")
    if len(chosen) < history.MIN_COMPARE:
        st.info(f"Elija al menos {history.MIN_COMPARE} corridas para compararlas.")
        return None
    return [by_id[i] for i in chosen]


# ------------------------------------------------------------------------------------------------ tabla de corridas

def runs_table(entries):
    st.subheader("Todas las corridas")
    c = st.columns(2)
    kinds = c[0].multiselect("Tipo", list(history.KIND_TEXT), default=list(history.KIND_TEXT),
                             format_func=history.KIND_TEXT.get, key="hist_kinds")
    statuses = c[1].multiselect("Estado", list(history.STATUS_TEXT), default=["finished"],
                                format_func=history.status_text, key="hist_statuses",
                                help="Por defecto solo las terminadas: son las que tienen resultados completos.")
    shown = history.filter_entries(entries, kinds, statuses)
    if not shown:
        st.info("Ninguna corrida coincide con los filtros.")
        return
    st.dataframe(cached_table(shown), hide_index=True, width="stretch")
    st.caption("La más nueva primero. «Resultado» en las pruebas de carga es el peor p99 de todos los pasos y si todos "
               "cumplen E2; en los experimentos, el T_total medio de A y B y cuánto baja de A a B. Las cifras de aquí no "
               "son oficiales (ver el aviso de arriba).")


def notes_section(entries):
    with st.expander("Poner una nota a una corrida"):
        st.caption("Una frase para reconocerla después (por ejemplo «sin Grafana, 3 réplicas»). Se guarda en un archivo "
                   f"`{history.NOTE_FILE}` dentro de la carpeta de la corrida; no cambia nada más. Hasta {history.NOTE_MAX} "
                   "caracteres, solo texto.")
        by_id = {(e["kind"], e["id"]): e for e in entries}
        pick = st.selectbox("Corrida", list(by_id), format_func=lambda k: entry_label(by_id[k]), key="hist_note_pick")
        kind, run_id = pick
        text = st.text_input("Nota", value=by_id[pick]["note"], max_chars=history.NOTE_MAX, key=f"hist_note_{kind}_{run_id}")
        if st.button("Guardar la nota", key="hist_note_save"):
            try:
                saved = history.save_note(kind, run_id, text)
                cached_table.clear()
                st.success("Nota guardada." if saved else "Nota borrada.")
            except (ValueError, OSError) as error:
                st.error(str(error))


# ------------------------------------------------------------------------------------------------ comparar cargas

def compare_loads(entries):
    st.subheader("Comparar pruebas de carga")
    runs = [e for e in entries if e["kind"] == history.LOAD and e["status"] == "finished"]
    if len(runs) < 1:
        st.info("Aún no hay pruebas de carga terminadas para comparar.")
        return
    chosen = pick_runs(runs, "hist_cmp_load", "Pruebas de carga")
    baseline = cached_baseline()
    official = st.checkbox("Incluir la medición oficial (bench/results)", False, key="hist_cmp_load_official",
                           disabled=baseline is None)
    if baseline is None:
        st.caption("La medición oficial de `bench/results` no se puede leer con fiabilidad desde aquí (los archivos crudos "
                   "mezclan repeticiones; el informe publicado es `bench/results/report-pico.md`), así que no se incluye.")
    if chosen is None:
        return
    rows_by_run = {e["id"]: history.load_rows(e["run"]) for e in chosen}
    if official and baseline:
        rows_by_run[history.OFFICIAL_LABEL] = baseline
    if not any(rows_by_run.values()):
        st.warning("Ninguna de las corridas elegidas dejó resultados por paso.")
        return
    for note in history.load_notes([e["run"] for e in chosen]):
        st.warning(note, icon=":material/warning:")
    table = history.aligned_load_table(rows_by_run)
    st.markdown("**Resultados por paso, alineados por réplicas y tasa pico** (un paso que una corrida no hizo sale vacío)")
    st.dataframe(table, hide_index=True, width="stretch",
                 column_config={c: NUM for c in ("p50 (ms)", "p95 (ms)", "p99 (ms)")})
    st.markdown("**p99 por paso** (ms; menos es mejor, la meta E2 es 200 ms)")
    st.bar_chart(history.p99_chart_frame(rows_by_run), height=300, stack=False, sort=False)
    diff = history.config_diff({e["id"]: history.load_config_flat(e["run"]) for e in chosen})
    st.markdown("**En qué se diferencian las configuraciones** (solo lo que cambia)")
    if diff.empty:
        st.caption("Las configuraciones son idénticas.")
    else:
        st.dataframe(diff, hide_index=True, width="stretch")
    st.download_button("Descargar la comparación (CSV)", history.to_csv(table), file_name="comparacion-carga.csv",
                       mime="text/csv", key="hist_dl_load")


# ------------------------------------------------------------------------------------------------ comparar experimentos

def compare_experiments(entries):
    st.subheader("Comparar experimentos")
    runs = [e for e in entries if e["kind"] == history.EXPERIMENT and e["status"] == "finished"]
    if len(runs) < 1:
        st.info("Aún no hay experimentos terminados para comparar.")
        return
    chosen = pick_runs(runs, "hist_cmp_exp", "Experimentos")
    official = st.checkbox("Incluir resultados oficiales de la tesis", False, key="hist_cmp_exp_official")
    if chosen is None:
        return
    table, chart, flats, notes = history.compare_experiments([e["run"] for e in chosen], official)
    for note in notes:
        (st.error if note.startswith("VARIANTE") else st.warning)(note, icon=":material/warning:")
    if table.empty:
        st.warning("Ninguna de las corridas elegidas tiene resultados legibles.")
        return
    st.markdown("**Resultados por corrida y métrica** (A = reactivo, B = asistido; A − B positivo = B mejora)")
    st.dataframe(table, hide_index=True, width="stretch",
                 column_config={c: NUM for c in ("Media A", "Media B", "A − B (media)", "Mediana A", "Mediana B",
                                                 "A − B (mediana)")})
    st.markdown("**T_total medio de A y de B por corrida** (segundos)")
    st.bar_chart(chart, height=300, stack=False, sort=False)
    diff = history.config_diff(flats)
    st.markdown("**En qué se diferencian las configuraciones** (solo lo que cambia)")
    if diff.empty:
        st.caption("Las configuraciones son idénticas.")
    else:
        st.dataframe(diff, hide_index=True, width="stretch")
    st.download_button("Descargar la comparación (CSV)", history.to_csv(table), file_name="comparacion-experimentos.csv",
                       mime="text/csv", key="hist_dl_exp")


# ------------------------------------------------------------------------------------------------ borrar

def delete_section(entries):
    deletable = [e for e in entries if e["status"] != "running"]
    with st.expander("Borrar una corrida"):
        st.caption("Borra **solo la carpeta de esa corrida** en `bench/lab-runs/` (sus resultados, su registro y su nota). "
                   "No se puede deshacer. Una corrida en marcha no se puede borrar: deténgala primero. Los resultados "
                   "oficiales nunca se tocan.")
        if not deletable:
            st.info("No hay corridas que se puedan borrar.")
            return
        by_id = {(e["kind"], e["id"]): e for e in deletable}
        pick = st.selectbox("Corrida a borrar", list(by_id), format_func=lambda k: entry_label(by_id[k]),
                            key="hist_del_pick")
        confirmed = st.checkbox("Confirmo que quiero borrar esta corrida", False, key=f"hist_del_ok_{pick[0]}_{pick[1]}")
        if st.button("Borrar la corrida", disabled=not confirmed, icon=":material/delete:", key="hist_del_btn"):
            try:
                history.delete_run(*pick)
                cached_table.clear()
                st.session_state["hist_message"] = f"Corrida {pick[1]} borrada."
                st.rerun()
            except (ValueError, OSError) as error:
                st.error(str(error))


def render():
    if message := st.session_state.pop("hist_message", None):
        st.success(message)
    st.markdown("Aquí están **todas las corridas** de las pestañas 2 y 3. Puede filtrarlas, ponerles una nota, "
                "**compararlas** entre sí y borrar las que ya no necesite.")
    entries = history.all_runs()
    if not entries:
        st.info("Aún no hay corridas. Lance una prueba de carga (pestaña 2) o un experimento (pestaña 3) y aparecerá aquí.")
        return
    runs_table(entries)
    notes_section(entries)
    st.divider()
    compare_loads(entries)
    st.divider()
    compare_experiments(entries)
    st.divider()
    delete_section(entries)
