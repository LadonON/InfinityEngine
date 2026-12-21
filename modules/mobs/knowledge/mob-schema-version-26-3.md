---
title: "Versioning mob definitions on Paper 26.3"
minecraft_versions: ["26.3"]
pack_format: 97
paper_api_version: "26.3"
verified_by: "DefinitionParserTest schema tests and checkpoints/stage10/recovery/schema-test.log; live /ie validate after deployment"
sources:
  - "plugins/infinityengine/src/main/java/dev/infinityengine/define/DefinitionParser.java"
  - "plugins/infinityengine/src/test/java/dev/infinityengine/define/DefinitionParserTest.java"
  - "server/libraries/io/papermc/paper/paper-api/26.3.build.277-stable"
date: 2026-12-21
---

# Versioning mob definitions on Paper 26.3

Write `schema-version: 1` at the root of `mob.yml`. The parser treats an omitted version as version 1 so existing definitions continue to load. An unsupported or non-integer version disables only that definition and reports the file and supported version through `/ie validate`.

The live check loaded four valid mobs while rejecting a malformed mob and a version 999 fixture. The version 999 fixture loaded before the version check was added. New files from `mobtool draft` include version 1.
