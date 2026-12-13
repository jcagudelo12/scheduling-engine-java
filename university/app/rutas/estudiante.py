"""Lo del estudiante autenticado: sus datos, sus asignaturas y la inscripción."""
from fastapi import APIRouter, Depends, HTTPException

from .. import esquemas, reglas
from ..deps import conexion, estudiante_actual

router = APIRouter()


@router.get("/estudiantes/me", tags=["estudiante"], summary="Mis datos", response_model=esquemas.Yo)
def yo(codigo: str = Depends(estudiante_actual), con=Depends(conexion)):
    est = con.execute("""SELECT e.codigo, e.nombre, e.programa, p.nombre AS programa_nombre, e.semestre
                         FROM estudiantes e JOIN programas p ON p.slug = e.programa WHERE e.codigo = %s""", (codigo,)).fetchone()
    if not est:
        raise HTTPException(404, "El estudiante no existe.")
    return est


@router.get("/estudiantes/me/asignaturas", tags=["estudiante"], summary="Asignaturas que puedo inscribir",
            response_model=list[esquemas.Asignatura])
def mis_asignaturas(codigo: str = Depends(estudiante_actual), con=Depends(conexion)):
    return reglas.asignaturas_habilitadas(con, codigo)


@router.get("/estudiantes/me/inscripciones", tags=["estudiante"], summary="Mis inscripciones", response_model=esquemas.MisInscripciones)
def mis_inscripciones(codigo: str = Depends(estudiante_actual), con=Depends(conexion)):
    return reglas.inscripciones_de(con, codigo)


@router.post("/inscripciones", status_code=201, tags=["inscripción"], summary="Inscribirme en un grupo", response_model=esquemas.Inscrita)
def inscribirme(cuerpo: esquemas.Inscribir, codigo: str = Depends(estudiante_actual), con=Depends(conexion)):
    """Errores: 403 asignatura no habilitada; 409 sin cupo, choque de horario o ya inscrito; 422 tope de créditos."""
    return reglas.inscribir(con, codigo, cuerpo.grupo)


@router.post("/inscripciones/lote", status_code=201, tags=["inscripción"], summary="Inscribirme en varios grupos a la vez",
             response_model=esquemas.LoteInscrito)
def inscribirme_en_lote(cuerpo: esquemas.InscribirLote, codigo: str = Depends(estudiante_actual), con=Depends(conexion)):
    """Todo o nada: si un grupo falla (sin cupo, choque de horario, tope de créditos...) no se inscribe ninguno. El error
    trae `codigo` (el motivo, por ejemplo `sin_cupo`) y `grupo` (cuál falló). Lo usa la página /app/ con la combinación
    que eligió el estudiante."""
    return reglas.inscribir_lote(con, codigo, cuerpo.grupos)


@router.delete("/inscripciones/{grupo}", tags=["inscripción"], summary="Cancelar mi inscripción (devuelve el cupo)",
               response_model=esquemas.Cancelada)
def cancelar(grupo: str, codigo: str = Depends(estudiante_actual), con=Depends(conexion)):
    return reglas.cancelar(con, codigo, grupo)
