# Inventario Personal Jerarquico

Aplicacion Android para gestionar un inventario personal organizado como una jerarquia de ubicaciones, contenedores e items. El objetivo es poder representar casos reales como:

```text
Casa
  Estudio
    Estanteria A
      Caja roja
        Caja negra
          Camara Sony A7 IV
          Objetivo 50 mm
          Bolsa de cables
            Cable USB-C
```

La app esta construida con Kotlin, Jetpack Compose y SQLite local, sin servidor externo.

## Funcionalidades

- Vista de arbol expandible para navegar la jerarquia.
- Sangria compacta para que los subniveles profundos sigan siendo legibles.
- Busqueda por nombre, codigo, descripcion, ruta o etiqueta.
- Filtros por tipo: lugares, contenedores e items.
- Resumen de items, activos y valor total.
- Alta de nodos en la raiz o directamente dentro de un lugar/contenedor.
- Detalle de cada nodo con ruta completa, cantidad, estado, valor, fecha y etiquetas.
- Movimiento de nodos entre ubicaciones, evitando ciclos jerarquicos.
- Base de datos SQLite precargada con datos de ejemplo.

## Modelo de datos

El inventario se basa en una tabla principal `node`, donde cada registro puede ser:

- `place`: una ubicacion, por ejemplo `Casa`, `Estudio` o `Salon`.
- `container`: un contenedor fisico, por ejemplo `Caja roja` o `Bolsa de cables`.
- `item`: un objeto inventariado, por ejemplo una camara, documento o cable.

Cada nodo puede tener un `parent_id`, lo que permite construir la jerarquia. Los items no pueden contener hijos.

La base tambien incluye:

- `node_closure`: tabla de cierre para consultar ancestros y descendientes.
- `tag` y `node_tag`: etiquetas reutilizables.
- `attribute_definition` y `node_attribute`: atributos personalizados tipados.
- `movement_log`: historial de movimientos.
- Vistas para busqueda, rutas completas y resumen de contenedores.

## Base de datos

La base local se crea en:

```text
app/src/main/java/com/example/menu_002/InventoryDatabase.kt
```

El esquema original fue adaptado desde MySQL a SQLite:

- `BIGINT UNSIGNED` se reemplazo por `INTEGER`.
- `ENUM` se reemplazo por `TEXT` con `CHECK`.
- `AUTO_INCREMENT` se reemplazo por `INTEGER PRIMARY KEY AUTOINCREMENT`.
- Triggers y vistas se reescribieron con sintaxis compatible con SQLite.
- La logica de procedimientos almacenados se implemento en Kotlin.

## Interfaz

La pantalla principal esta en:

```text
app/src/main/java/com/example/menu_002/MainActivity.kt
```

La gestion jerarquica se organiza alrededor de:

- `HierarchyPanel`: lista principal en forma de arbol.
- `NodeRow`: fila compacta con indicador de profundidad.
- `AddNodeDialog`: alta de lugares, contenedores o items.
- `MoveNodeDialog`: movimiento de nodos a otra ubicacion.
- `NodeDetailDialog`: detalle y acciones del nodo seleccionado.

## Compilacion

Desde la raiz del proyecto:

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat assembleDebug
```

Tambien se puede abrir directamente desde Android Studio y ejecutar la configuracion `app`.

## APK generado

Despues de compilar, el APK debug queda en:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Notas

- La app guarda los datos en SQLite local del dispositivo.
- Si se cambia el esquema, se debe aumentar `DATABASE_VERSION` en `InventoryDatabase.kt`.
- Actualmente la app esta orientada a uso local/personal; no incluye sincronizacion en la nube ni autenticacion.
