<p align="center">
  <img src="frontend/public/idtc_logo.png" width="180" alt="iDTC">
</p>

<h1 align="center">Intelligent Diseña Tu Curso (iDTC)</h1>

---

**iDTC** es una aplicación web para equipos docentes universitarios. Permite preparar programas y planificaciones, registrar cambios durante el dictado y consultar información sobre el desarrollo de un curso.

iDTC fue desarrollado como proyecto de grado de Ingeniería en Computación de la Facultad de Ingeniería de la Universidad de la República y toma como antecedente a [Diseña Tu Curso](https://github.com/disenatucurso/disenatucursodocente) (DTC).

![Listado de planificaciones y desarrollos disponibles en Docencia](frontend/public/main_sc.png)

## ¿Cómo se organiza un curso?

El trabajo en iDTC se organiza en tres etapas:

- **Programa:** reúne la propuesta del curso, incluidos sus objetivos, contenidos, forma de evaluación y bibliografía.
- **Planificación:** parte de un programa publicado y organiza la propuesta para un período académico, con sus módulos, actividades y evaluaciones.
- **Desarrollo:** representa un dictado de la planificación y permite registrar lo que sucede durante la cursada.

Si durante el dictado el equipo necesita modificar la planificación, puede crear una revisión e indicar el motivo del cambio. La planificación original y las revisiones quedan disponibles para consultar el recorrido del curso. Además, la bitácora del desarrollo permite registrar observaciones y decisiones del dictado.

## Funcionalidades

### Programas y planificaciones

- Crear, publicar, consultar, duplicar y archivar programas y planificaciones.
- Organizar la planificación en módulos o unidades, con sus actividades y evaluaciones.
- Importar bibliografía desde Zotero.
- Exportar programas y planificaciones a PDF y elegir qué secciones y campos incluir.

### Desarrollo y seguimiento del curso

- Crear desarrollos a partir de la planificación original o de una de sus revisiones.
- Compartir programas, planificaciones y desarrollos con otros docentes, con permisos de consulta o edición.
- Registrar observaciones y decisiones del dictado en la bitácora.
- Crear revisiones de la planificación y consultar el historial de cambios y sus motivos.
- Importar respaldos, calificaciones y registros de actividad desde Moodle.
- Consultar indicadores de participación, entregas y calificaciones en el tablero de seguimiento y en la ficha de cada estudiante.
- Revisar alertas y generar sugerencias de acciones a partir de los datos del curso.

### Asistencia inteligente

- Consultar al asistente sobre un programa, una planificación o un desarrollo.
- Incorporar documentos de referencia al curso y adjuntar archivos a una conversación.
- Consultar las fuentes utilizadas en cada respuesta y retomar conversaciones anteriores.

### Administración y preferencias

- Gestionar usuarios y roles.
- Configurar formularios desde el editor administrativo y publicar nuevas versiones.
- Configurar los proveedores, modelos de lenguaje y fuentes de información del asistente.
- Elegir el tema de la aplicación y usarla en español, inglés o portugués.

## Capturas

**Planificación:** el equipo docente organiza la información del curso en módulos y unidades.

![Formulario de planificación con la sección de módulos y unidades](frontend/public/help/guia-plan-modulos.webp)

**Bitácora:** durante el desarrollo se pueden registrar observaciones y decisiones del dictado.

![Bitácora de un desarrollo de Fundamentos de Bases de Datos](frontend/public/help/guia-desarrollo-bitacora.webp)

**Tablero de seguimiento:** a partir de los datos importados desde Moodle, el tablero muestra los indicadores disponibles para el dictado.

![Tablero de seguimiento con datos importados de EVA/Moodle](frontend/public/help/guia-tablero-inicio.webp)

**Asistente inteligente:** las conversaciones utilizan y muestran las fuentes usadas para responder.

![Conversación con el asistente y una referencia al contexto del programa](frontend/public/help/guia-asistente-conversaciones.webp)

El manual docente está disponible desde la opción **Ayuda** del perfil.

## Form Maker

[Form Maker](backend/ontology-formmaker) es una biblioteca Java para configurar formularios a partir de una ontología. El módulo utiliza las clases y propiedades definidas en OWL junto con las restricciones SHACL para ofrecer los campos disponibles y validar los datos ingresados. También administra las definiciones y versiones de los formularios.

En iDTC, el administrador utiliza el editor para organizar los campos y publicar las versiones que recibe el equipo docente. La aplicación proporciona la ontología y las restricciones, determina qué formulario corresponde a cada operación y se encarga de los permisos y del ciclo de vida del curso.

## Tecnologías

- **Frontend:** Nuxt, Vue y TypeScript.
- **Backend:** Java y Spring Boot, con Form Maker integrado como biblioteca.
- **Persistencia:** H2 o PostgreSQL para los datos relacionales y RDF4J para el grafo académico.
- **Asistencia inteligente:** Spring AI y proveedores configurables para la generación de respuestas y la búsqueda en documentos.

## Ejecución local

### Requisitos

- JDK 25.
- Node.js (>=24).

El repositorio incluye Maven Wrapper, por lo que no es necesario instalar Maven por separado.

### Backend

Para probar iDTC sin configurar el asistente, agregar la siguiente línea al archivo `backend/.env`:

```dotenv
AI_ENABLED=false
```

Por defecto, la aplicación utiliza una base H2 y un repositorio RDF4J locales. Desde la raíz del proyecto ejecutar:

```sh
cd backend
./mvnw package
java -jar idtc/target/idtc-1.0.0.jar
```

El backend escucha en el puerto `8080`.

En una instalación nueva con la configuración predeterminada, las migraciones crean dos cuentas de ejemplo:

| Rol | Correo | Contraseña |
| --- | --- | --- |
| Administrador | `admin@idtc.edu.uy` | `admin123` |
| Docente | `docente@idtc.edu.uy` | `docente123` |


### Frontend

En otra terminal, desde la raíz del proyecto, ejecutar:

```sh
cd frontend
npm ci
npm run dev
```

La aplicación queda corriendo en: [http://localhost:3000](http://localhost:3000).

### Archivos de configuración

| Archivo | Qué se configura |
| --- | --- |
| [backend/.env.example](backend/.env.example) | Bases de datos, correo, Zotero y proveedores de IA. |
| [application.yaml](backend/idtc/src/main/resources/application.yaml) | Valores por defecto del backend, autenticación y orígenes permitidos. |
| [frontend/.env.example](frontend/.env.example) | URL de la API, tipografía y colores de la aplicación. |
| [nuxt.config.ts](frontend/nuxt.config.ts) | Módulos de Nuxt, idiomas y redirección de solicitudes a la API. |
| [Ontología OWL y restricciones SHACL](backend/idtc/src/main/resources/semantic/base) | Clases, propiedades y restricciones de los datos del curso. |

Para conservar las sesiones entre reinicios, configurar `JWT_SECRET` en `backend/.env` con una clave aleatoria en Base64. Si se omite, se genera una nueva en cada arranque. El perfil `prod` requiere una clave explícita.

Para habilitar el asistente, cambiar `AI_ENABLED` a `true`, revisar las opciones de IA en `backend/.env.example` y configurar el proveedor y el modelo desde la administración. Las claves de proveedor que se agregan desde la aplicación se cifran con `AI_KEY_ENCRYPTION_KEY`.

## Autores

- Lucas Ausquiz
- Federico Gutierrez
- Valentina Pereira

## Licencia

El proyecto se distribuye bajo la [PolyForm Shield License 1.0.0](LICENSE).
