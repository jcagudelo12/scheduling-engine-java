# 0018. Distribuir aparte los controladores JDBC de licencia no permisiva (MySQL, MariaDB y Oracle)

- **Estado:** Aceptado
- **Fecha:** 2026-12-12
- **Relacionado con:** [0016](0016-sdk-para-cualquier-base-sql.md) (el SDK lee cualquier base SQL; este ADR cambia solo **cómo viajan** los controladores), [0007](0007-sdk-de-integracion-propio.md) (el SDK)

## Contexto

- Todo lo que distribuimos debe poder usarse en producción **sin condiciones de licencia**. El jar sombreado del SDK (`sched-sdk.jar`) mezclaba en un solo archivo los controladores JDBC de las cinco bases:

  | Controlador | Licencia | ¿Se puede mezclar en nuestro jar? |
  |---|---|---|
  | PostgreSQL | BSD-2-Clause | Sí |
  | SQL Server (`mssql-jdbc`) | MIT | Sí |
  | MySQL Connector/J | GPL-2.0 con la excepción FOSS de Oracle | No: arrastra obligaciones de copyleft a lo que se distribuye con él |
  | MariaDB Connector/J | LGPL-2.1 | No: exige poder reemplazar la biblioteca, y un jar sombreado la fusiona con otras |
  | Oracle `ojdbc11` | Oracle Free Use Terms and Conditions (FUTC) | No: licencia propia con condiciones |

- Distribuir cada uno de esos tres **tal como los publica su autor** (jar original, sin modificar, con el texto de su licencia al lado) sí está permitido.

## Decisión

- **`sched-sdk.jar` contiene solo código de licencia permisiva:** PostgreSQL, SQL Server, gRPC, protobuf, guava, Prometheus y el resto (Apache-2.0, BSD, MIT). Lleva `META-INF/LICENSE` y `META-INF/NOTICE` fusionados y un `THIRD-PARTY.txt` generado con cada componente y su licencia (más `THIRD-PARTY-EMBEBIDOS.txt`, a mano, con lo que viaja dentro de otros jar: Netty, SCRAM).
- **MySQL, MariaDB y Oracle se distribuyen aparte**, como jar originales en una carpeta `drivers/` junto a `sched-sdk.jar`, cada uno con su `LICENSE-*.txt`. La universidad deja solo los de la base que usa.
- **Cómo los encuentra el SDK: classpath con comodín.** Se arranca con
  `java --enable-native-access=ALL-UNNAMED -cp "sched-sdk.jar:drivers/*" sched.sdk.Main` (en Windows, `;` en lugar de `:`). La JVM expande `drivers/*` a todos los `.jar` de la carpeta y JDBC los registra solo (`META-INF/services/java.sql.Driver`). **`java -jar sched-sdk.jar` sigue funcionando** para PostgreSQL y SQL Server, que van dentro.
- **Si falta el controlador**, el SDK lo dice al arrancar (código de salida 2) con el comando exacto que hay que usar, en lugar de fallar más tarde con un "No suitable driver".
- **Maven** copia los tres jar originales a `sdk/target/drivers/` (`maven-dependency-plugin`, `copy-dependencies`) junto con sus licencias (`sdk/src/drivers-licencias/`). Son dependencias de alcance `test`: las pruebas multibase las tienen en el classpath, y `shade` no las empaqueta.
- **La imagen Docker del SDK** copia `sdk/target/drivers` a `/app/drivers` y arranca con `-cp /app/sched-sdk.jar:/app/drivers/*`: una sola imagen sirve para las cinco bases. Distribuir la imagen con esos jar sin modificar y con sus licencias está permitido. La universidad puede quitar los que no usa con una imagen derivada (`RUN rm /app/drivers/<jar>`).
- **Nada del comportamiento del SDK cambia**: mismas variables, mismas consultas, mismo dialecto por prefijo de la URL.

## Consecuencias

- Quien usa PostgreSQL o SQL Server no hace nada distinto. Quien usa MySQL, MariaDB u Oracle arranca con `-cp ... drivers/*` en lugar de `-jar` (la imagen Docker ya lo hace por él).
- El jar sombreado baja de ~35 MB a ~24 MB, y queda limpio para redistribuir.
- Hay un paso más de empaquetado (los jar de `drivers/` viajan con el SDK) y un archivo a mantener a mano: el texto de las licencias de `sdk/src/drivers-licencias/` (el de MySQL trae la versión del controlador; revisarlo al subir su versión).
- Las versiones de los tres controladores siguen siendo las que gestiona Spring Boot.

## Alternativas consideradas

- **Dejarlos dentro del jar sombreado** (ADR 0016 original): lo más cómodo (un solo archivo), pero mezcla código GPL, LGPL y de licencia propia en lo que distribuimos. Descartada por licencias.
- **Cargarlos desde una carpeta con un `URLClassLoader` propio** (`SDK_DRIVERS_DIR`) y un *shim* que registre cada controlador en `DriverManager` (`DriverManager` ignora los controladores cargados por otro cargador de clases, así que haría falta una clase puente por controlador): código propio que mantener y que puede fallar de formas sutiles (cargadores de clases, SPI). Descartada: el classpath con comodín lo hace la JVM sin una línea nuestra.
- **Listar los jar en `Class-Path:` del manifiesto** (para no cambiar `java -jar`): el manifiesto no admite comodines, así que habría que fijar los nombres con versión y cambiarlos en cada actualización; agregar un controlador distinto no sería posible sin reconstruir el jar. Descartada.
- **Una imagen Docker por base:** más imágenes que publicar y probar para ahorrar unos MB. Descartada: una imagen con los tres jar aparte, que la universidad puede recortar.
