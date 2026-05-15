package com.example.menu_002

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class InventoryNode(
    val id: Long,
    val parentId: Long?,
    val kind: String,
    val code: String?,
    val name: String,
    val description: String?,
    val quantity: Double,
    val unit: String,
    val status: String,
    val fragile: Boolean,
    val acquiredOn: String?,
    val purchasePrice: Double?,
    val path: String,
    val tags: String
)

data class InventorySummary(
    val totalNodes: Int,
    val totalItems: Int,
    val totalContainers: Int,
    val activeItems: Int,
    val totalValue: Double
)

class InventoryDatabase(context: Context) :
    SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("PRAGMA foreign_keys = ON")
        createSchema(db)
        seedData(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP VIEW IF EXISTS vw_node_search")
        db.execSQL("DROP VIEW IF EXISTS vw_container_summary")
        db.execSQL("DROP VIEW IF EXISTS vw_node_path")
        listOf(
            "movement_log",
            "node_attribute",
            "attribute_definition",
            "node_tag",
            "tag",
            "node_closure",
            "node"
        ).forEach { db.execSQL("DROP TABLE IF EXISTS $it") }
        onCreate(db)
    }

    fun getSummary(): InventorySummary {
        readableDatabase.rawQuery(
            """
            SELECT
                COUNT(*) AS total_nodes,
                SUM(CASE WHEN node_kind = 'item' THEN 1 ELSE 0 END) AS total_items,
                SUM(CASE WHEN node_kind IN ('place','container') THEN 1 ELSE 0 END) AS total_containers,
                SUM(CASE WHEN node_kind = 'item' AND status = 'active' THEN 1 ELSE 0 END) AS active_items,
                COALESCE(SUM(CASE WHEN node_kind = 'item' THEN purchase_price ELSE 0 END), 0) AS total_value
            FROM node
            """.trimIndent(),
            emptyArray()
        ).use { cursor ->
            cursor.moveToFirst()
            return InventorySummary(
                totalNodes = cursor.getInt(0),
                totalItems = cursor.getInt(1),
                totalContainers = cursor.getInt(2),
                activeItems = cursor.getInt(3),
                totalValue = cursor.getDouble(4)
            )
        }
    }

    fun searchNodes(query: String = "", kind: String? = null): List<InventoryNode> {
        val args = mutableListOf<String>()
        val where = mutableListOf<String>()
        if (query.isNotBlank()) {
            where += "(n.name LIKE ? OR n.code LIKE ? OR n.description LIKE ? OR vp.full_path LIKE ? OR tags LIKE ?)"
            val like = "%${query.trim()}%"
            repeat(5) { args += like }
        }
        if (!kind.isNullOrBlank() && kind != "all") {
            where += "n.node_kind = ?"
            args += kind
        }
        val whereSql = if (where.isEmpty()) "" else "WHERE ${where.joinToString(" AND ")}"

        readableDatabase.rawQuery(
            """
            SELECT
                n.node_id,
                n.parent_id,
                n.node_kind,
                n.code,
                n.name,
                n.description,
                n.quantity,
                n.unit,
                n.status,
                n.is_fragile,
                n.acquired_on,
                n.purchase_price,
                COALESCE(vp.full_path, n.name) AS full_path,
                COALESCE(GROUP_CONCAT(DISTINCT t.name), '') AS tags
            FROM node n
            LEFT JOIN vw_node_path vp ON vp.node_id = n.node_id
            LEFT JOIN node_tag nt ON nt.node_id = n.node_id
            LEFT JOIN tag t ON t.tag_id = nt.tag_id
            $whereSql
            GROUP BY n.node_id
            ORDER BY vp.full_path COLLATE NOCASE
            """.trimIndent(),
            args.toTypedArray()
        ).use { cursor ->
            val nodes = mutableListOf<InventoryNode>()
            while (cursor.moveToNext()) {
                nodes += InventoryNode(
                    id = cursor.getLong(0),
                    parentId = if (cursor.isNull(1)) null else cursor.getLong(1),
                    kind = cursor.getString(2),
                    code = cursor.getStringOrNull(3),
                    name = cursor.getString(4),
                    description = cursor.getStringOrNull(5),
                    quantity = cursor.getDouble(6),
                    unit = cursor.getString(7),
                    status = cursor.getString(8),
                    fragile = cursor.getInt(9) == 1,
                    acquiredOn = cursor.getStringOrNull(10),
                    purchasePrice = if (cursor.isNull(11)) null else cursor.getDouble(11),
                    path = cursor.getString(12),
                    tags = cursor.getString(13)
                )
            }
            return nodes
        }
    }

    fun getContainerOptions(): List<InventoryNode> =
        searchNodes(kind = null).filter { it.kind == "place" || it.kind == "container" }

    fun getDescendantIds(nodeId: Long): Set<Long> {
        readableDatabase.rawQuery(
            "SELECT descendant_id FROM node_closure WHERE ancestor_id = ?",
            arrayOf(nodeId.toString())
        ).use { cursor ->
            val ids = mutableSetOf<Long>()
            while (cursor.moveToNext()) {
                ids += cursor.getLong(0)
            }
            return ids
        }
    }

    fun addNode(
        parentId: Long?,
        kind: String,
        code: String?,
        name: String,
        description: String?,
        quantity: Double,
        unit: String,
        fragile: Boolean,
        purchasePrice: Double?
    ): Long {
        val values = ContentValues().apply {
            put("parent_id", parentId)
            put("node_kind", kind)
            put("code", code?.takeIf { it.isNotBlank() })
            put("name", name.trim())
            put("description", description?.takeIf { it.isNotBlank() })
            put("quantity", quantity)
            put("unit", unit.ifBlank { "unidad" })
            put("is_fragile", if (fragile) 1 else 0)
            put("purchase_price", purchasePrice)
        }
        return writableDatabase.insertOrThrow("node", null, values)
    }

    fun moveNode(nodeId: Long, newParentId: Long?, actor: String = "app", reason: String? = null) {
        writableDatabase.beginTransaction()
        try {
            val oldParent = readableDatabase.rawQuery(
                "SELECT parent_id FROM node WHERE node_id = ?",
                arrayOf(nodeId.toString())
            ).use { cursor ->
                require(cursor.moveToFirst()) { "El nodo a mover no existe." }
                if (cursor.isNull(0)) null else cursor.getLong(0)
            }
            ContentValues().also { it.put("parent_id", newParentId) }.let {
                writableDatabase.update("node", it, "node_id = ?", arrayOf(nodeId.toString()))
            }
            ContentValues().apply {
                put("node_id", nodeId)
                put("old_parent_id", oldParent)
                put("new_parent_id", newParentId)
                put("actor", actor)
                put("reason", reason)
            }.let { writableDatabase.insertOrThrow("movement_log", null, it) }
            rebuildClosure(writableDatabase)
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
    }

    private fun createSchema(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE node (
                node_id INTEGER PRIMARY KEY AUTOINCREMENT,
                parent_id INTEGER NULL REFERENCES node(node_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
                node_kind TEXT NOT NULL CHECK (node_kind IN ('place','container','item')),
                code TEXT NULL UNIQUE,
                name TEXT NOT NULL,
                description TEXT NULL,
                quantity REAL NOT NULL DEFAULT 1.000 CHECK (quantity > 0),
                unit TEXT NOT NULL DEFAULT 'unidad',
                status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active','archived','lost','disposed')),
                is_fragile INTEGER NOT NULL DEFAULT 0 CHECK (is_fragile IN (0,1)),
                acquired_on TEXT NULL,
                purchase_price REAL NULL CHECK (purchase_price IS NULL OR purchase_price >= 0),
                created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_node_parent ON node(parent_id, status, name)")
        db.execSQL("CREATE INDEX idx_node_kind_status ON node(node_kind, status)")

        db.execSQL(
            """
            CREATE TABLE node_closure (
                ancestor_id INTEGER NOT NULL REFERENCES node(node_id) ON DELETE CASCADE ON UPDATE RESTRICT,
                descendant_id INTEGER NOT NULL REFERENCES node(node_id) ON DELETE CASCADE ON UPDATE RESTRICT,
                depth INTEGER NOT NULL CHECK (depth >= 0),
                PRIMARY KEY (ancestor_id, descendant_id)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_closure_desc_depth ON node_closure(descendant_id, depth, ancestor_id)")
        db.execSQL("CREATE INDEX idx_closure_ancestor_depth ON node_closure(ancestor_id, depth, descendant_id)")

        db.execSQL(
            """
            CREATE TABLE tag (
                tag_id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE,
                slug TEXT NOT NULL UNIQUE,
                created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE node_tag (
                node_id INTEGER NOT NULL REFERENCES node(node_id) ON DELETE CASCADE ON UPDATE RESTRICT,
                tag_id INTEGER NOT NULL REFERENCES tag(tag_id) ON DELETE CASCADE ON UPDATE RESTRICT,
                created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
                PRIMARY KEY (node_id, tag_id)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_node_tag_tag ON node_tag(tag_id, node_id)")

        db.execSQL(
            """
            CREATE TABLE attribute_definition (
                attribute_id INTEGER PRIMARY KEY AUTOINCREMENT,
                code TEXT NOT NULL UNIQUE,
                name TEXT NOT NULL UNIQUE,
                data_type TEXT NOT NULL CHECK (data_type IN ('text','number','date','boolean')),
                unit TEXT NULL,
                is_required INTEGER NOT NULL DEFAULT 0 CHECK (is_required IN (0,1)),
                is_searchable INTEGER NOT NULL DEFAULT 1 CHECK (is_searchable IN (0,1)),
                created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_attribute_type_searchable ON attribute_definition(data_type, is_searchable)")

        db.execSQL(
            """
            CREATE TABLE node_attribute (
                node_id INTEGER NOT NULL REFERENCES node(node_id) ON DELETE CASCADE ON UPDATE RESTRICT,
                attribute_id INTEGER NOT NULL REFERENCES attribute_definition(attribute_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
                value_text TEXT NULL,
                value_number REAL NULL,
                value_date TEXT NULL,
                value_boolean INTEGER NULL CHECK (value_boolean IS NULL OR value_boolean IN (0,1)),
                created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
                CHECK (
                    (CASE WHEN value_text IS NOT NULL THEN 1 ELSE 0 END) +
                    (CASE WHEN value_number IS NOT NULL THEN 1 ELSE 0 END) +
                    (CASE WHEN value_date IS NOT NULL THEN 1 ELSE 0 END) +
                    (CASE WHEN value_boolean IS NOT NULL THEN 1 ELSE 0 END) = 1
                ),
                PRIMARY KEY (node_id, attribute_id)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_node_attribute_text ON node_attribute(attribute_id, value_text)")
        db.execSQL("CREATE INDEX idx_node_attribute_number ON node_attribute(attribute_id, value_number)")
        db.execSQL("CREATE INDEX idx_node_attribute_date ON node_attribute(attribute_id, value_date)")
        db.execSQL("CREATE INDEX idx_node_attribute_boolean ON node_attribute(attribute_id, value_boolean)")

        db.execSQL(
            """
            CREATE TABLE movement_log (
                movement_id INTEGER PRIMARY KEY AUTOINCREMENT,
                node_id INTEGER NOT NULL REFERENCES node(node_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
                old_parent_id INTEGER NULL REFERENCES node(node_id) ON DELETE SET NULL ON UPDATE RESTRICT,
                new_parent_id INTEGER NULL REFERENCES node(node_id) ON DELETE SET NULL ON UPDATE RESTRICT,
                actor TEXT NULL,
                reason TEXT NULL,
                moved_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_movement_node_time ON movement_log(node_id, moved_at)")
        db.execSQL("CREATE INDEX idx_movement_old_parent ON movement_log(old_parent_id, moved_at)")
        db.execSQL("CREATE INDEX idx_movement_new_parent ON movement_log(new_parent_id, moved_at)")

        createTriggers(db)
        createViews(db)
    }

    private fun createTriggers(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TRIGGER bi_node_parent_exists
            BEFORE INSERT ON node
            WHEN NEW.parent_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM node WHERE node_id = NEW.parent_id)
            BEGIN
                SELECT RAISE(ABORT, 'El parent_id no existe.');
            END
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TRIGGER bi_node_parent_not_item
            BEFORE INSERT ON node
            WHEN NEW.parent_id IS NOT NULL AND EXISTS (
                SELECT 1 FROM node WHERE node_id = NEW.parent_id AND node_kind = 'item'
            )
            BEGIN
                SELECT RAISE(ABORT, 'Un nodo de tipo item no puede contener hijos.');
            END
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TRIGGER bu_node_not_self_parent
            BEFORE UPDATE OF parent_id ON node
            WHEN NEW.parent_id IS NOT NULL AND NEW.parent_id = NEW.node_id
            BEGIN
                SELECT RAISE(ABORT, 'Un nodo no puede ser su propio padre.');
            END
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TRIGGER bu_node_parent_not_item
            BEFORE UPDATE OF parent_id ON node
            WHEN NEW.parent_id IS NOT NULL AND EXISTS (
                SELECT 1 FROM node WHERE node_id = NEW.parent_id AND node_kind = 'item'
            )
            BEGIN
                SELECT RAISE(ABORT, 'Un nodo de tipo item no puede contener hijos.');
            END
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TRIGGER bu_node_no_cycle
            BEFORE UPDATE OF parent_id ON node
            WHEN NEW.parent_id IS NOT NULL AND EXISTS (
                SELECT 1 FROM node_closure
                WHERE ancestor_id = NEW.node_id AND descendant_id = NEW.parent_id
            )
            BEGIN
                SELECT RAISE(ABORT, 'Movimiento invalido: el nuevo padre esta dentro del subarbol del nodo.');
            END
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TRIGGER ai_node_closure
            AFTER INSERT ON node
            BEGIN
                INSERT INTO node_closure (ancestor_id, descendant_id, depth)
                VALUES (NEW.node_id, NEW.node_id, 0);
                INSERT INTO node_closure (ancestor_id, descendant_id, depth)
                SELECT ancestor_id, NEW.node_id, depth + 1
                FROM node_closure
                WHERE descendant_id = NEW.parent_id;
            END
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TRIGGER au_node_updated_at
            AFTER UPDATE ON node
            BEGIN
                UPDATE node SET updated_at = CURRENT_TIMESTAMP WHERE node_id = NEW.node_id;
            END
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TRIGGER bi_node_attribute_type
            BEFORE INSERT ON node_attribute
            WHEN NOT EXISTS (
                SELECT 1 FROM attribute_definition ad
                WHERE ad.attribute_id = NEW.attribute_id
                  AND (
                    (ad.data_type = 'text' AND NEW.value_text IS NOT NULL) OR
                    (ad.data_type = 'number' AND NEW.value_number IS NOT NULL) OR
                    (ad.data_type = 'date' AND NEW.value_date IS NOT NULL) OR
                    (ad.data_type = 'boolean' AND NEW.value_boolean IS NOT NULL)
                  )
            )
            BEGIN
                SELECT RAISE(ABORT, 'La columna de valor no coincide con el tipo del atributo.');
            END
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TRIGGER bu_node_attribute_type
            BEFORE UPDATE ON node_attribute
            WHEN NOT EXISTS (
                SELECT 1 FROM attribute_definition ad
                WHERE ad.attribute_id = NEW.attribute_id
                  AND (
                    (ad.data_type = 'text' AND NEW.value_text IS NOT NULL) OR
                    (ad.data_type = 'number' AND NEW.value_number IS NOT NULL) OR
                    (ad.data_type = 'date' AND NEW.value_date IS NOT NULL) OR
                    (ad.data_type = 'boolean' AND NEW.value_boolean IS NOT NULL)
                  )
            )
            BEGIN
                SELECT RAISE(ABORT, 'La columna de valor no coincide con el tipo del atributo.');
            END
            """.trimIndent()
        )
    }

    private fun createViews(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE VIEW vw_node_path AS
            SELECT
                d.node_id,
                d.code,
                d.name,
                d.node_kind,
                d.status,
                MAX(c.depth) AS level_from_root,
                GROUP_CONCAT(a.name, ' / ') AS full_path
            FROM node d
            JOIN node_closure c ON c.descendant_id = d.node_id
            JOIN node a ON a.node_id = c.ancestor_id
            GROUP BY d.node_id
            ORDER BY c.depth DESC
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE VIEW vw_container_summary AS
            SELECT
                p.node_id,
                p.code,
                p.name,
                p.node_kind,
                COUNT(c.node_id) AS direct_children,
                SUM(CASE WHEN c.node_kind = 'item' THEN 1 ELSE 0 END) AS direct_items,
                SUM(CASE WHEN c.node_kind IN ('place','container') THEN 1 ELSE 0 END) AS direct_subcontainers
            FROM node p
            LEFT JOIN node c ON c.parent_id = p.node_id
            WHERE p.node_kind IN ('place','container')
            GROUP BY p.node_id
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE VIEW vw_node_search AS
            SELECT
                n.node_id,
                n.code,
                n.name,
                n.node_kind,
                n.status,
                vp.full_path,
                GROUP_CONCAT(DISTINCT t.name) AS tags
            FROM node n
            LEFT JOIN vw_node_path vp ON vp.node_id = n.node_id
            LEFT JOIN node_tag nt ON nt.node_id = n.node_id
            LEFT JOIN tag t ON t.tag_id = nt.tag_id
            GROUP BY n.node_id
            """.trimIndent()
        )
    }

    private fun seedData(db: SQLiteDatabase) {
        val casaId = insertNode(db, null, "place", "CASA", "Casa", "Raiz del inventario")
        val estudioId = insertNode(db, casaId, "place", "ESTUDIO", "Estudio", "Despacho principal")
        val salonId = insertNode(db, casaId, "place", "SALON", "Salon", "Salon principal")
        val estanteriaId = insertNode(db, estudioId, "place", "ESTANTERIA_A", "Estanteria A", "Estanteria metalica")
        val cajaRojaId = insertNode(db, estanteriaId, "container", "CAJA_ROJA", "Caja roja", "Caja grande de plastico")
        val cajaNegraId = insertNode(db, cajaRojaId, "container", "CAJA_NEGRA", "Caja negra", "Caja mediana dentro de la caja roja")
        val bolsaCablesId = insertNode(db, cajaNegraId, "container", "BOLSA_CABLES", "Bolsa de cables", "Bolsa organizadora con cables y adaptadores")
        val camaraId = insertNode(db, cajaNegraId, "item", "CAMARA_SONY_A7", "Camara Sony A7 IV", "Cuerpo de camara mirrorless", fragile = true, price = 8500000.0, acquiredOn = "2024-02-15")
        val objetivoId = insertNode(db, cajaNegraId, "item", "OBJETIVO_50", "Objetivo 50 mm", "Objetivo fijo luminoso", fragile = true, price = 1800000.0, acquiredOn = "2024-02-15")
        val cableId = insertNode(db, bolsaCablesId, "item", "CABLE_USBC_01", "Cable USB-C", "Cable USB-C de 1 metro", price = 45000.0, acquiredOn = "2025-01-10")
        val cajaFuerteId = insertNode(db, salonId, "container", "CAJA_FUERTE", "Caja fuerte", "Caja fuerte empotrada")
        val pasaporteId = insertNode(db, cajaFuerteId, "item", "PASAPORTE", "Pasaporte", "Documento de viaje")

        mapOf(
            "fotografia" to "fotografia",
            "electronica" to "electronica",
            "cables" to "cables",
            "documentos" to "documentos",
            "fragil" to "fragil",
            "viaje" to "viaje"
        ).forEach { (name, slug) -> insertTag(db, name, slug) }

        tagNodes(db, camaraId, "fotografia", "electronica", "fragil")
        tagNodes(db, objetivoId, "fotografia", "fragil")
        tagNodes(db, cableId, "electronica", "cables")
        tagNodes(db, pasaporteId, "documentos", "viaje")

        val attributes = mapOf(
            "marca" to insertAttribute(db, "marca", "Marca", "text"),
            "modelo" to insertAttribute(db, "modelo", "Modelo", "text"),
            "numero_serie" to insertAttribute(db, "numero_serie", "Numero de serie", "text"),
            "color" to insertAttribute(db, "color", "Color", "text"),
            "valor_compra" to insertAttribute(db, "valor_compra", "Valor de compra", "number", "COP"),
            "fecha_compra" to insertAttribute(db, "fecha_compra", "Fecha de compra", "date"),
            "fecha_vencimiento" to insertAttribute(db, "fecha_vencimiento", "Fecha de vencimiento", "date"),
            "critico_viaje" to insertAttribute(db, "critico_viaje", "Critico para viaje", "boolean")
        )

        insertTextAttribute(db, camaraId, attributes.getValue("marca"), "Sony")
        insertTextAttribute(db, camaraId, attributes.getValue("modelo"), "A7 IV")
        insertTextAttribute(db, camaraId, attributes.getValue("numero_serie"), "SN-A7IV-001")
        insertTextAttribute(db, camaraId, attributes.getValue("color"), "Negro")
        insertTextAttribute(db, objetivoId, attributes.getValue("marca"), "Sony")
        insertTextAttribute(db, objetivoId, attributes.getValue("modelo"), "FE 50mm F1.8")
        insertTextAttribute(db, objetivoId, attributes.getValue("color"), "Negro")
        insertTextAttribute(db, cableId, attributes.getValue("marca"), "Anker")
        insertTextAttribute(db, cableId, attributes.getValue("color"), "Negro")
        insertNumberAttribute(db, camaraId, attributes.getValue("valor_compra"), 8500000.0)
        insertNumberAttribute(db, objetivoId, attributes.getValue("valor_compra"), 1800000.0)
        insertNumberAttribute(db, cableId, attributes.getValue("valor_compra"), 45000.0)
        insertDateAttribute(db, camaraId, attributes.getValue("fecha_compra"), "2024-02-15")
        insertDateAttribute(db, objetivoId, attributes.getValue("fecha_compra"), "2024-02-15")
        insertDateAttribute(db, cableId, attributes.getValue("fecha_compra"), "2025-01-10")
        insertDateAttribute(db, pasaporteId, attributes.getValue("fecha_vencimiento"), "2031-06-30")
        insertBooleanAttribute(db, pasaporteId, attributes.getValue("critico_viaje"), true)
    }

    private fun insertNode(
        db: SQLiteDatabase,
        parentId: Long?,
        kind: String,
        code: String,
        name: String,
        description: String,
        fragile: Boolean = false,
        price: Double? = null,
        acquiredOn: String? = null
    ): Long = db.insertOrThrow(
        "node",
        null,
        ContentValues().apply {
            put("parent_id", parentId)
            put("node_kind", kind)
            put("code", code)
            put("name", name)
            put("description", description)
            put("is_fragile", if (fragile) 1 else 0)
            put("purchase_price", price)
            put("acquired_on", acquiredOn)
        }
    )

    private fun insertTag(db: SQLiteDatabase, name: String, slug: String): Long =
        db.insertOrThrow("tag", null, ContentValues().apply {
            put("name", name)
            put("slug", slug)
        })

    private fun tagNodes(db: SQLiteDatabase, nodeId: Long, vararg slugs: String) {
        slugs.forEach { slug ->
            val tagId = db.rawQuery("SELECT tag_id FROM tag WHERE slug = ?", arrayOf(slug)).use {
                it.moveToFirst()
                it.getLong(0)
            }
            db.insertOrThrow("node_tag", null, ContentValues().apply {
                put("node_id", nodeId)
                put("tag_id", tagId)
            })
        }
    }

    private fun insertAttribute(db: SQLiteDatabase, code: String, name: String, type: String, unit: String? = null): Long =
        db.insertOrThrow("attribute_definition", null, ContentValues().apply {
            put("code", code)
            put("name", name)
            put("data_type", type)
            put("unit", unit)
        })

    private fun insertTextAttribute(db: SQLiteDatabase, nodeId: Long, attributeId: Long, value: String) {
        db.insertOrThrow("node_attribute", null, ContentValues().apply {
            put("node_id", nodeId)
            put("attribute_id", attributeId)
            put("value_text", value)
        })
    }

    private fun insertNumberAttribute(db: SQLiteDatabase, nodeId: Long, attributeId: Long, value: Double) {
        db.insertOrThrow("node_attribute", null, ContentValues().apply {
            put("node_id", nodeId)
            put("attribute_id", attributeId)
            put("value_number", value)
        })
    }

    private fun insertDateAttribute(db: SQLiteDatabase, nodeId: Long, attributeId: Long, value: String) {
        db.insertOrThrow("node_attribute", null, ContentValues().apply {
            put("node_id", nodeId)
            put("attribute_id", attributeId)
            put("value_date", value)
        })
    }

    private fun insertBooleanAttribute(db: SQLiteDatabase, nodeId: Long, attributeId: Long, value: Boolean) {
        db.insertOrThrow("node_attribute", null, ContentValues().apply {
            put("node_id", nodeId)
            put("attribute_id", attributeId)
            put("value_boolean", if (value) 1 else 0)
        })
    }

    private fun rebuildClosure(db: SQLiteDatabase) {
        db.execSQL("DELETE FROM node_closure")
        db.execSQL(
            """
            INSERT INTO node_closure (ancestor_id, descendant_id, depth)
            WITH RECURSIVE closure_seed(ancestor_id, descendant_id, depth) AS (
                SELECT node_id, node_id, 0 FROM node
                UNION ALL
                SELECT closure_seed.ancestor_id, child.node_id, closure_seed.depth + 1
                FROM closure_seed
                JOIN node child ON child.parent_id = closure_seed.descendant_id
            )
            SELECT ancestor_id, descendant_id, depth FROM closure_seed
            """.trimIndent()
        )
    }

    private fun android.database.Cursor.getStringOrNull(index: Int): String? =
        if (isNull(index)) null else getString(index)

    companion object {
        private const val DATABASE_NAME = "personal_inventory.db"
        private const val DATABASE_VERSION = 1
    }
}
