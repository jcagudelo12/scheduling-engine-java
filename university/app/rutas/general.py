from fastapi import APIRouter

from .. import esquemas
from ..deps import CONEXION

router = APIRouter()


@router.get("/salud", tags=["general"], summary="Estado del servicio", response_model=esquemas.Salud)
def salud(con=CONEXION):
    con.execute("SELECT 1")
    return {"estado": "ok"}
