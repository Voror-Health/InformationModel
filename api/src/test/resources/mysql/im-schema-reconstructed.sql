-- ------------------------------------------------------------------------------------------------------------------
-- TEST ONLY. Information Model tables as used by the DAL (org.endeavourhealth.im.dal), for MySql84IntegrationTest.
--
-- The DDL of the live IM database is not in any source we have: InformationModel/database/03.tables.sql is an
-- older, JSON-based design that the DAL no longer matches (and its map_value_node_lookup index names a column that
-- doesn't exist). These tables are reconstructed from the DAL's SQL and from the INSERTs in the database/*.sql data
-- scripts (concept: document, id, scheme, code, name, description; concept_property_*: dbid, group, property,
-- value; value_set / value_set_member from 50.ValueSets-OCS.sql; term map, TCT and map_* tables from 03.tables.sql).
-- Column sizes and indexes are guesses. Written for MySQL 8.4 (utf8mb4, InnoDB, default strict sql_mode).
-- ------------------------------------------------------------------------------------------------------------------

DROP TABLE IF EXISTS map_value_node_regex;
DROP TABLE IF EXISTS map_value_node_lookup;
DROP TABLE IF EXISTS map_value_node;
DROP TABLE IF EXISTS map_context;
DROP TABLE IF EXISTS map_node;
DROP TABLE IF EXISTS value_set_member;
DROP TABLE IF EXISTS value_set;
DROP TABLE IF EXISTS concept_tct;
DROP TABLE IF EXISTS concept_term_map;
DROP TABLE IF EXISTS concept_property_data;
DROP TABLE IF EXISTS concept_property_object;
DROP TABLE IF EXISTS concept;
DROP TABLE IF EXISTS document;

CREATE TABLE document (
    dbid    INT AUTO_INCREMENT,
    path    VARCHAR(255) NOT NULL,
    version VARCHAR(10)  NOT NULL DEFAULT '0.0.1',
    draft   BOOLEAN      NOT NULL DEFAULT FALSE,
    PRIMARY KEY (dbid),
    UNIQUE INDEX document_path_uq (path)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE concept (
    dbid        INT AUTO_INCREMENT,
    document    INT          NOT NULL,
    id          VARCHAR(140) COLLATE utf8mb4_bin NOT NULL,
    draft       BOOLEAN      NOT NULL DEFAULT FALSE,
    name        VARCHAR(255),
    description TEXT,
    scheme      INT,
    code        VARCHAR(50)  COLLATE utf8mb4_bin,
    use_count   INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (dbid),
    UNIQUE INDEX concept_id_uq (id),
    UNIQUE INDEX concept_scheme_code_uq (scheme, code),
    INDEX concept_code_idx (code),
    INDEX concept_name_idx (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE concept_property_object (
    dbid     INT NOT NULL,
    `group`  INT NOT NULL DEFAULT 0,
    property INT NOT NULL,
    value    INT NOT NULL,
    INDEX cpo_dbid_property_idx (dbid, property),
    INDEX cpo_value_property_idx (value, property)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE concept_property_data (
    dbid     INT NOT NULL,
    `group`  INT NOT NULL DEFAULT 0,
    property INT NOT NULL,
    value    VARCHAR(400) NOT NULL,
    INDEX cpd_dbid_property_idx (dbid, property)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE concept_term_map (
    term      VARCHAR(256) NOT NULL,
    type      INT          NOT NULL,
    target    INT          NOT NULL,
    draft     BOOLEAN      NOT NULL DEFAULT TRUE,
    published VARCHAR(10),
    updated   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (term, type),
    INDEX concept_term_map_draft (draft)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE concept_tct (
    source   INT NOT NULL,
    property INT NOT NULL,
    target   INT NOT NULL,
    level    INT NOT NULL,
    PRIMARY KEY (source, property, target),
    KEY concept_tct_source_property_level_idx (source, property, level),
    KEY concept_tct_property_target_idx (property, target)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE value_set (
    dbid INT AUTO_INCREMENT,
    id   VARCHAR(50)  NOT NULL,
    name VARCHAR(150) NOT NULL,
    PRIMARY KEY (dbid),
    UNIQUE INDEX value_set_id_uq (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE value_set_member (
    dbid      INT AUTO_INCREMENT,
    value_set INT NOT NULL,
    concept   INT NOT NULL,
    PRIMARY KEY (dbid),
    UNIQUE INDEX value_set_member_value_set_uq (value_set, concept)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE map_node (
    id      INT AUTO_INCREMENT,
    node    VARCHAR(200),
    concept INT     NOT NULL,
    target  INT,
    draft   BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (id),
    UNIQUE INDEX map_node_uq (node)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE map_context (
    id       INT AUTO_INCREMENT,
    provider INT,
    `system` INT,
    `schema` VARCHAR(50),
    `table`  VARCHAR(100),
    `column` VARCHAR(250),
    node     INT,
    draft    BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (id),
    UNIQUE INDEX map_context_uq (provider, `system`, `schema`, `table`, `column`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE map_value_node (
    id          INT AUTO_INCREMENT,
    node        INT          NOT NULL,
    code_scheme INT,
    `function`  VARCHAR(200) NOT NULL DEFAULT 'Lookup()',   -- must be quoted in DDL on 8.4 (03.tables.sql didn't)
    PRIMARY KEY (id),
    UNIQUE INDEX map_value_node_uq (node, code_scheme)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE map_value_node_lookup (
    id         INT AUTO_INCREMENT,
    value_node INT     NOT NULL,
    value      VARCHAR(250),
    concept    INT     NOT NULL,
    draft      BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (id),
    UNIQUE INDEX map_value_node_lookup_uq (value_node, value)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE map_value_node_regex (
    id         INT AUTO_INCREMENT,
    value_node INT NOT NULL,
    value      VARCHAR(250),
    regex      VARCHAR(250),
    priority   INT NOT NULL DEFAULT 0,
    concept    INT NOT NULL,
    PRIMARY KEY (id),
    INDEX map_value_node_regex_idx (value_node, value)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ------------------------------------------------------------------------------------------------------------------
-- Seed data
-- ------------------------------------------------------------------------------------------------------------------
INSERT INTO document (dbid, path, version) VALUES (1, 'InformationModel/dm/core', '1.0.0');

INSERT INTO concept (dbid, document, id, name, scheme, code) VALUES
    (1,  1, 'is_subtype_of',          'Is subtype of',          NULL, NULL),
    (2,  1, 'CodeScheme',             'Code scheme',            NULL, NULL),
    (3,  1, 'SNOMED',                 'SNOMED CT',              NULL, NULL),
    (4,  1, 'code_prefix',            'Code prefix',            NULL, NULL),
    (5,  1, 'is_equivalent_to',       'Is equivalent to',       NULL, NULL),
    (6,  1, 'SN_22298006',            'Myocardial infarction',  3,    '22298006'),
    (7,  1, 'READ2',                  'Read 2',                 NULL, NULL),
    (8,  1, 'R2_G30..',               'Acute myocardial infarction', 7, 'G30..'),
    (9,  1, 'CM_DiscoveryCode',       'Discovery code',         NULL, NULL),
    (10, 1, 'CM_TermType1',           'Test term type',         9,    'TT1'),
    (11, 1, 'DM_aAndEDepartmentType', 'A&E department type',    NULL, NULL),
    (12, 1, 'CM_Org_Barts',           'Barts',                  NULL, NULL),
    (13, 1, 'CM_Sys_Cerner',          'Cerner',                 NULL, NULL),
    (14, 1, 'SN_57054005',            'Acute MI',               3,    '57054005');

-- schemes are subtypes of CodeScheme, with a code prefix
INSERT INTO concept_property_object (dbid, `group`, property, value) VALUES
    (3, 0, 1, 2), (7, 0, 1, 2), (9, 0, 1, 2),
    (8, 0, 5, 6),                               -- R2_G30.. is_equivalent_to SN_22298006
    (14, 0, 1, 6);                              -- SN_57054005 is_subtype_of SN_22298006
INSERT INTO concept_property_data (dbid, `group`, property, value) VALUES
    (3, 0, 4, 'SN_'), (7, 0, 4, 'R2_'), (9, 0, 4, 'CM_');

INSERT INTO concept_term_map (term, type, target, draft) VALUES ('heart attack', 10, 6, FALSE);

INSERT INTO value_set (dbid, id, name) VALUES (1, 'VSET_MI', 'Myocardial infarction');
INSERT INTO value_set_member (value_set, concept) VALUES (1, 6);

INSERT INTO map_node (id, node, concept, draft) VALUES (1, '/CDS/EMGCY/DPT_TYP', 11, FALSE);
INSERT INTO map_context (provider, `system`, `schema`, `table`, `column`, node, draft)
    VALUES (12, 13, 'CDS', 'emergency', 'department_type', 1, FALSE);
