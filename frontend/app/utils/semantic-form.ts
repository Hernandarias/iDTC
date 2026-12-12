import type { CompiledFormNode, FormDefaultExpression } from '~/types/forms'
import type {
  OntologyRecommendation,
  OntologyRecommendationSemanticValue,
  SemanticCondition,
  SemanticLiteral,
  SemanticOption,
  SemanticResourceSubmission,
  SemanticValueSubmission,
} from '~/types/semantic'
import { clonePlain } from '~/utils/clone'
import {
  isSemanticNumericDatatype,
  relationUsesReferenceInput,
  semanticDatatypeName,
} from '~/utils/semantic-input'

export function createSemanticResource(classIri: string): SemanticResourceSubmission {
  return {
    classIri,
    properties: {},
  }
}

export function createEmbeddedSemanticResource(classIri: string): SemanticResourceSubmission {
  let suffix = `${Date.now()}-${Math.random().toString(36).slice(2, 9)}`
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) {
    suffix = crypto.randomUUID()
  }
  return {
    id: `urn:idtc:draft:${suffix}`,
    classIri,
    properties: {},
  }
}

//elige una clase concreta válida para crear un recurso embebido
export function defaultRelationClassIri(node: Pick<CompiledFormNode, 'semantic' | 'recommendation'>): string {
  if (node.recommendation && node.semantic?.rangeClassIri) {
    return node.semantic.rangeClassIri
  }
  const allowedClassIri = node.semantic?.allowedClasses?.[0]?.iri
  if (allowedClassIri) {
    return allowedClassIri
  }
  return node.semantic?.rangeClassIri || ''
}

//aplica los valores iniciales del formulario sin reemplazar la validación semántica
export function applyFormDefaults(
  resource: SemanticResourceSubmission,
  nodes: CompiledFormNode[],
): SemanticResourceSubmission {
  const next = clonePlain(resource)
  applyFormDefaultsInPlace(next, nodes)
  return next
}

export function recalculateDerivedFormValues(
  resource: SemanticResourceSubmission,
  nodes: CompiledFormNode[],
): SemanticResourceSubmission {
  const next = clonePlain(resource)
  recalculateDerivedFormValuesInPlace(next, nodes)
  return next
}

function recalculateDerivedFormValuesInPlace(
  resource: SemanticResourceSubmission,
  nodes: CompiledFormNode[],
): void {
  const currentNodes = directCompiledPropertyNodes(nodes)
  for (const relation of currentNodes.filter((node) => node.type === 'RELATION')) {
    const propertyIri = relation.propertyIri || relation.semantic?.iri
    if (!propertyIri) {
      continue
    }
    for (const value of resource.properties[propertyIri] || []) {
      if (value.kind === 'EMBEDDED_RESOURCE') {
        recalculateDerivedFormValuesInPlace(value.resource, relation.children)
      }
    }
  }

  const derivedNodes = currentNodes.filter(
    (node) => node.type === 'PROPERTY' && isReadOnlyDerivedDefault(node),
  )
  for (let pass = 0; pass < Math.min(derivedNodes.length, 8); pass += 1) {
    let changed = false
    for (const node of derivedNodes) {
      if (!node.defaultExpression || !isNodeActiveForResource(node, resource)) {
        continue
      }
      const propertyIri = node.propertyIri || node.semantic?.iri
      if (!propertyIri) {
        continue
      }
      const value = evaluateDefaultExpression(node.defaultExpression, node, resource)
      const current = resource.properties[propertyIri] || []
      if (value === null || value === undefined || Number.isNaN(value)) {
        if (current.length) {
          Reflect.deleteProperty(resource.properties, propertyIri)
          changed = true
        }
        continue
      }
      const currentLiteral = current.find((item) => item.kind === 'LITERAL')
      if (current.length !== 1 || currentLiteral?.kind !== 'LITERAL' || currentLiteral.literal !== value) {
        resource.properties[propertyIri] = [{ kind: 'LITERAL', literal: value }]
        changed = true
      }
    }
    if (!changed) {
      break
    }
  }
}

function isReadOnlyDerivedDefault(node: CompiledFormNode): boolean {
  if (!node.defaultExpression || node.managedBySystem) {
    return false
  }
  if (!node.readOnly && node.semantic?.editable !== false) {
    return false
  }
  return (
    node.defaultExpression.kind === 'FIELD' ||
    node.defaultExpression.kind === 'NUMERIC_OPERATION' ||
    (node.defaultExpression.kind === 'DATE_OPERATION' &&
      (node.defaultExpression.dateSource === 'FIELD' || node.defaultExpression.amountMode === 'FIELD'))
  )
}

function applyStaticPropertyDefault(
  resource: SemanticResourceSubmission,
  node: CompiledFormNode,
  propertyIri: string,
): void {
  if (node.managedBySystem) {
    return
  }
  const values = resource.properties[propertyIri] || []
  if (values.length) {
    return
  }
  if (node.defaultValue !== null && node.defaultValue !== undefined) {
    resource.properties[propertyIri] = [{ kind: 'LITERAL', literal: node.defaultValue }]
  } else if (
    node.semantic?.required &&
    !node.semantic.systemManaged &&
    node.semantic.editable !== false &&
    node.semantic.kind === 'DATATYPE' &&
    semanticDatatypeName(node.semantic.datatype) === 'boolean'
  ) {
    //los booleanos obligatorios parten de false cuando no se configuró otro valor
    resource.properties[propertyIri] = [{ kind: 'LITERAL', literal: false }]
  }
}

function applyRelationDefaults(
  resource: SemanticResourceSubmission,
  node: CompiledFormNode,
  propertyIri: string,
): void {
  let relationValues = resource.properties[propertyIri] || []
  let isReference = node.ownership === 'REFERENCE'
  if (node.semantic) {
    isReference = relationUsesReferenceInput(node.semantic, node.ownership)
  }
  const defaultClassIri = defaultRelationClassIri(node)
  if (node.autoCreate && !relationValues.length && !isReference && defaultClassIri) {
    relationValues = [
      {
        kind: 'EMBEDDED_RESOURCE',
        resource: createEmbeddedSemanticResource(defaultClassIri),
      },
    ]
    resource.properties[propertyIri] = relationValues
  }
  for (const value of relationValues) {
    if (value.kind !== 'EMBEDDED_RESOURCE') {
      continue
    }
    const allowedClasses = node.semantic?.allowedClasses || []
    const isRangeClass = !value.resource.classIri || value.resource.classIri === node.semantic?.rangeClassIri
    const isAllowedConcrete = allowedClasses.some((option) => option.iri === value.resource.classIri)
    const comparisonMode = node.recommendation?.strategy?.trim().toLocaleUpperCase() === 'ONTOLOGY_SIMILARITY'
    let inferredClass: string | null = null
    if (!comparisonMode && (isRangeClass || !isAllowedConcrete)) {
      inferredClass = inferConcreteClassFromProperties(value.resource, node.children)
    }
    if (comparisonMode && node.semantic?.rangeClassIri) {
      //la comparación describe el perfil sin asignarle una clase candidata
      value.resource.classIri = node.semantic.rangeClassIri
    } else if (inferredClass && allowedClasses.some((option) => option.iri === inferredClass)) {
      value.resource.classIri = inferredClass
    } else if (!isRangeClass && !isAllowedConcrete && allowedClasses.length) {
      value.resource.classIri = defaultClassIri || value.resource.classIri
    }
    applyFormDefaultsInPlace(value.resource, node.children)
  }
}

function applyDynamicDefaultExpressions(
  resource: SemanticResourceSubmission,
  nodes: CompiledFormNode[],
): void {
  //evalúa defaults dinámicos después de los fijos y permite dependencias entre campos sin depender del orden visual
  const propertyNodes = directCompiledPropertyNodes(nodes).filter((node) => node.type === 'PROPERTY')
  for (let pass = 0; pass < Math.min(propertyNodes.length, 8); pass += 1) {
    let changed = false
    for (const node of propertyNodes) {
      if (!node.defaultExpression || node.managedBySystem || !isNodeActiveForResource(node, resource)) {
        continue
      }
      const propertyIri = node.propertyIri || node.semantic?.iri
      if (!propertyIri || (resource.properties[propertyIri] || []).length) {
        continue
      }
      const value = evaluateDefaultExpression(node.defaultExpression, node, resource)
      if (value === null || value === undefined || Number.isNaN(value)) {
        continue
      }
      resource.properties[propertyIri] = [{ kind: 'LITERAL', literal: value }]
      changed = true
    }
    if (!changed) {
      break
    }
  }
}

function applyFormDefaultsInPlace(resource: SemanticResourceSubmission, nodes: CompiledFormNode[]): void {
  for (const node of nodes) {
    if (!isNodeActiveForResource(node, resource)) {
      continue
    }
    if (node.type === 'TAB' || node.type === 'SECTION' || node.type === 'GROUP') {
      applyFormDefaultsInPlace(resource, node.children)
      continue
    }

    const propertyIri = node.propertyIri || node.semantic?.iri
    if (!propertyIri) {
      continue
    }
    const applicableClasses = node.semantic?.applicableClassIris || []
    if (
      applicableClasses.length &&
      !applicableClasses.includes(resource.classIri) &&
      resource.classIri !== node.contextClassIri
    ) {
      continue
    }

    if (node.type === 'PROPERTY') {
      applyStaticPropertyDefault(resource, node, propertyIri)
    } else {
      applyRelationDefaults(resource, node, propertyIri)
    }
  }

  applyDynamicDefaultExpressions(resource, nodes)
}

function evaluateDefaultExpression(
  expression: FormDefaultExpression,
  node: CompiledFormNode,
  resource: SemanticResourceSubmission,
): SemanticLiteral | null {
  if (expression.kind === 'CURRENT_YEAR') {
    return new Date().getFullYear()
  }
  if (expression.kind === 'CURRENT_DATE') {
    return localDateValue(new Date())
  }
  if (expression.kind === 'CURRENT_DATETIME') {
    return new Date().toISOString()
  }
  if (expression.kind === 'UUID') {
    return randomUuid()
  }
  if (expression.kind === 'FIELD') {
    return literalFromProperty(resource, expression.sourcePropertyIri)
  }
  if (expression.kind === 'NUMERIC_OPERATION') {
    return evaluateNumericDefault(expression, resource)
  }
  if (expression.kind === 'DATE_OPERATION') {
    return evaluateDateDefault(expression, node, resource)
  }
  return null
}

function evaluateNumericDefault(
  expression: FormDefaultExpression,
  resource: SemanticResourceSubmission,
): number | null {
  const source = numericLiteral(resource, expression.sourcePropertyIri)
  let operand = finiteNumber(expression.operandValue)
  if (expression.operandMode === 'FIELD') {
    operand = numericLiteral(resource, expression.operandPropertyIri)
  }
  if (source === null || operand === null) {
    return null
  }
  let result: number
  if (expression.operator === 'ADD') {
    result = source + operand
  } else if (expression.operator === 'SUBTRACT') {
    result = source - operand
  } else if (expression.operator === 'MULTIPLY') {
    result = source * operand
  } else if (expression.operator === 'DIVIDE') {
    if (operand === 0) {
      return null
    }
    result = source / operand
  } else {
    return null
  }
  if (expression.roundingMode === 'CEILING') {
    return Math.ceil(result)
  }
  if (expression.roundingMode === 'FLOOR') {
    return Math.floor(result)
  }
  if (expression.roundingMode === 'HALF_UP') {
    return Math.sign(result) * Math.round(Math.abs(result))
  }
  if (expression.roundingMode === 'DOWN') {
    return Math.trunc(result)
  }
  return result
}

function evaluateDateDefault(
  expression: FormDefaultExpression,
  node: CompiledFormNode,
  resource: SemanticResourceSubmission,
): string | null {
  let rawSource = dateLiteral(resource, expression.sourcePropertyIri)
  if (expression.dateSource === 'CURRENT') {
    rawSource = new Date()
  }
  let amount = finiteNumber(expression.amountValue)
  if (expression.amountMode === 'FIELD') {
    amount = numericLiteral(resource, expression.amountPropertyIri)
  }
  if (!rawSource || amount === null || !expression.dateUnit) {
    return null
  }
  const date = new Date(rawSource.getTime())
  const wholeAmount = Math.trunc(amount)
  let signed = wholeAmount
  if (expression.operator === 'SUBTRACT') {
    signed = -wholeAmount
  }
  if (expression.dateUnit === 'MINUTES') {
    date.setMinutes(date.getMinutes() + signed)
  } else if (expression.dateUnit === 'HOURS') {
    date.setHours(date.getHours() + signed)
  } else if (expression.dateUnit === 'DAYS') {
    date.setDate(date.getDate() + signed)
  } else if (expression.dateUnit === 'WEEKS') {
    date.setDate(date.getDate() + signed * 7)
  } else if (expression.dateUnit === 'MONTHS') {
    date.setMonth(date.getMonth() + signed)
  } else if (expression.dateUnit === 'YEARS') {
    date.setFullYear(date.getFullYear() + signed)
  } else {
    return null
  }
  if (semanticDatatypeName(node.semantic?.datatype) === 'date') {
    return localDateValue(date)
  }
  return date.toISOString()
}

function literalFromProperty(
  resource: SemanticResourceSubmission,
  propertyIri?: string | null,
): SemanticLiteral | null {
  if (!propertyIri) {
    return null
  }
  const value = resource.properties[propertyIri]?.find((item) => item.kind === 'LITERAL')
  if (value?.kind === 'LITERAL') {
    return clonePlain(value.literal)
  }
  return null
}

function numericLiteral(resource: SemanticResourceSubmission, propertyIri?: string | null): number | null {
  return finiteNumber(literalFromProperty(resource, propertyIri))
}

function finiteNumber(value: unknown): number | null {
  if (typeof value !== 'number' && typeof value !== 'string') {
    return null
  }
  const number = Number(value)
  if (Number.isFinite(number)) {
    return number
  }
  return null
}

function dateLiteral(resource: SemanticResourceSubmission, propertyIri?: string | null): Date | null {
  const value = literalFromProperty(resource, propertyIri)
  if (typeof value !== 'string') {
    return null
  }
  if (/^\d{4}-\d{2}-\d{2}$/.test(value)) {
    const [year, month, day] = value.split('-').map(Number)
    if (year === undefined || month === undefined || day === undefined) {
      return null
    }
    const localDate = new Date(year, month - 1, day)
    if (Number.isNaN(localDate.getTime())) {
      return null
    }
    return localDate
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return null
  }
  return date
}

function localDateValue(date: Date): string {
  const year = date.getFullYear()
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${year}-${month}-${day}`
}

function randomUuid(): string {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) {
    return crypto.randomUUID()
  }
  return `${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

export function inferConcreteClassFromProperties(
  resource: SemanticResourceSubmission,
  nodes: CompiledFormNode[],
): string | null {
  if (!resource || !resource.properties) {
    return null
  }
  const directNodes = directCompiledPropertyNodes(nodes)
  const impliedSubclasses = new Set<string>()

  for (const node of directNodes) {
    const propertyIri = node.propertyIri || node.semantic?.iri
    if (!propertyIri || !resource.properties[propertyIri]?.length) {
      continue
    }
    const applicable = node.semantic?.applicableClassIris || []
    if (applicable.length === 1 && applicable[0]) {
      impliedSubclasses.add(applicable[0])
    }
  }

  if (impliedSubclasses.size === 1) {
    return Array.from(impliedSubclasses)[0] || null
  }
  return null
}

export function isNodeActiveForResource(
  node: CompiledFormNode,
  resource: SemanticResourceSubmission,
): boolean {
  if (!evaluateSemanticCondition(node.condition, resource)) {
    return false
  }

  const applicableClasses = node.semantic?.applicableClassIris || []
  const propertyIri = node.propertyIri || node.semantic?.iri
  const hasExistingValue = Boolean(propertyIri && resource.properties[propertyIri]?.length)
  return (
    !applicableClasses.length ||
    applicableClasses.includes(resource.classIri) ||
    resource.classIri === node.contextClassIri ||
    (Boolean(node.semantic?.rangeClassIri) && resource.classIri === node.semantic?.rangeClassIri) ||
    hasExistingValue
  )
}

export function adaptResourceToOntologyRecommendation(
  resource: SemanticResourceSubmission,
  candidate: OntologyRecommendation,
  nodes: CompiledFormNode[],
): SemanticResourceSubmission {
  const next = clonePlain(resource)
  const criteria = [...candidate.matchedCriteria, ...candidate.missingCriteria]
  for (const criterion of criteria) {
    const expected = criterion.expectedSemanticValues || []
    if (!expected.length) {
      continue
    }
    const node = directCompiledPropertyNodes(nodes).find(
      (item) => (item.propertyIri || item.semantic?.iri) === criterion.propertyIri,
    )
    const current = next.properties[criterion.propertyIri] || []
    const compatible = current.find((value) => expected.some((item) => semanticValueMatches(value, item)))
    if (compatible) {
      next.properties[criterion.propertyIri] = [clonePlain(compatible)]
      continue
    }
    next.properties[criterion.propertyIri] = [recommendationValue(expected[0]!, node)]
  }
  next.classIri = candidate.iri
  return next
}

export function recommendationMatchesResource(
  resource: SemanticResourceSubmission,
  candidate: OntologyRecommendation,
): boolean {
  const criteria = [...candidate.matchedCriteria, ...candidate.missingCriteria]
  return (
    criteria.length > 0 &&
    criteria.every((criterion) => {
      const expected = criterion.expectedSemanticValues || []
      const current = resource.properties[criterion.propertyIri] || []
      return (
        expected.length > 0 &&
        current.some((value) => expected.some((item) => semanticValueMatches(value, item)))
      )
    })
  )
}

function semanticValueMatches(
  current: SemanticValueSubmission,
  expected: OntologyRecommendationSemanticValue,
): boolean {
  if (current.kind === 'LITERAL' && expected.kind === 'LITERAL') {
    return String(current.literal) === expected.value
  }
  return (
    current.kind === 'REFERENCE' && expected.kind === 'REFERENCE' && current.referenceIri === expected.value
  )
}

function recommendationValue(
  expected: OntologyRecommendationSemanticValue,
  node: CompiledFormNode | undefined,
): SemanticValueSubmission {
  if (expected.kind === 'REFERENCE') {
    return { kind: 'REFERENCE', referenceIri: expected.value }
  }
  const datatype = semanticDatatypeName(node?.semantic?.datatype)
  if (datatype === 'boolean') {
    return { kind: 'LITERAL', literal: expected.value.toLocaleLowerCase() === 'true' }
  }
  if (datatype === 'number' || isSemanticNumericDatatype(node?.semantic?.datatype)) {
    const numeric = Number(expected.value)
    if (!Number.isNaN(numeric)) {
      return { kind: 'LITERAL', literal: numeric }
    }
  }
  return { kind: 'LITERAL', literal: expected.value }
}

export function projectSemanticResource(
  resource: SemanticResourceSubmission,
  nodes: CompiledFormNode[],
  preserveDeclaredClass = false,
): SemanticResourceSubmission {
  let inferredClass: string | null = null
  const isRangeClass =
    !resource.classIri ||
    directCompiledPropertyNodes(nodes).some((node) => node.contextClassIri === resource.classIri)
  if (!preserveDeclaredClass && isRangeClass) {
    inferredClass = inferConcreteClassFromProperties(resource, nodes)
  }
  const classIri = inferredClass || resource.classIri
  const projected: SemanticResourceSubmission = { classIri, properties: {} }
  if (resource.id) {
    projected.id = resource.id
  }
  if (resource.sourceId) {
    projected.sourceId = resource.sourceId
  }
  for (const node of directCompiledPropertyNodes(nodes)) {
    if (
      node.managedBySystem ||
      node.readOnly ||
      isReadOnlyDerivedDefault(node) ||
      !isNodeActiveForResource(node, resource)
    ) {
      continue
    }
    const propertyIri = node.propertyIri || node.semantic?.iri
    if (!propertyIri || !resource.properties[propertyIri]) {
      continue
    }
    if (node.type !== 'RELATION') {
      const values = resource.properties[propertyIri]
      //un texto vacío representa ausencia; no se conserva como literal RDF;
      const projectedValues = values.filter((value) => !(value.kind === 'LITERAL' && value.literal === ''))
      if (projectedValues.length) {
        projected.properties[propertyIri] = clonePlain(projectedValues)
      }
      continue
    }
    projected.properties[propertyIri] = resource.properties[propertyIri].map((value) => {
      if (value.kind !== 'EMBEDDED_RESOURCE') {
        return clonePlain(value)
      }
      const comparisonMode =
        node.recommendation?.strategy?.trim().toLocaleUpperCase() === 'ONTOLOGY_SIMILARITY'
      return {
        kind: 'EMBEDDED_RESOURCE',
        resource: projectSemanticResource(value.resource, node.children, comparisonMode),
      }
    })
  }
  return projected
}

function removeInapplicableSemanticProperties(
  resource: SemanticResourceSubmission,
  nodes: CompiledFormNode[],
): void {
  for (const node of directCompiledPropertyNodes(nodes)) {
    const propertyIri = node.propertyIri || node.semantic?.iri
    const applicable = node.semantic?.applicableClassIris || []
    if (
      propertyIri &&
      applicable.length &&
      !applicable.includes(resource.classIri) &&
      resource.classIri !== node.contextClassIri &&
      !(Boolean(node.semantic?.rangeClassIri) && resource.classIri === node.semantic?.rangeClassIri)
    ) {
      Reflect.deleteProperty(resource.properties, propertyIri)
    }
  }
}

export function changeSemanticResourceClass(
  resource: SemanticResourceSubmission,
  classIri: string,
  nodes: CompiledFormNode[],
): SemanticResourceSubmission {
  const next = clonePlain(resource)
  if (next.classIri === classIri) {
    return next
  }
  next.classIri = classIri
  removeInapplicableSemanticProperties(next, nodes)
  applyFormDefaultsInPlace(next, nodes)
  return next
}

//los campos ocultos por una condición también pierden sus valores; conservarlos enviaría triples incompatibles;
export function removeInactiveConditionedProperties(
  nodes: CompiledFormNode[],
  root: SemanticResourceSubmission,
): SemanticResourceSubmission {
  const next = clonePlain(root)
  cleanInactiveConditionedNodes(nodes, next)
  return next
}

function cleanInactiveConditionedNodes(
  nodes: CompiledFormNode[],
  resource: SemanticResourceSubmission,
): void {
  for (const node of nodes) {
    if (node.type !== 'PROPERTY' && node.type !== 'RELATION') {
      if (node.condition && !evaluateSemanticCondition(node.condition, resource)) {
        for (const descendant of directCompiledPropertyNodes([node])) {
          const propertyIri = descendant.propertyIri || descendant.semantic?.iri
          if (propertyIri) {
            Reflect.deleteProperty(resource.properties, propertyIri)
          }
        }
      } else {
        cleanInactiveConditionedNodes(node.children, resource)
      }
      continue
    }

    const propertyIri = node.propertyIri || node.semantic?.iri
    if (!propertyIri) {
      continue
    }
    if (node.condition && !evaluateSemanticCondition(node.condition, resource)) {
      Reflect.deleteProperty(resource.properties, propertyIri)
      continue
    }
    if (node.type !== 'RELATION') {
      continue
    }
    for (const value of resource.properties[propertyIri] || []) {
      if (value.kind === 'EMBEDDED_RESOURCE') {
        cleanInactiveConditionedNodes(node.children, value.resource)
      }
    }
  }
}

function semanticValues(
  resource: SemanticResourceSubmission,
  propertyIri: string,
): SemanticValueSubmission[] {
  return resource.properties[propertyIri] || []
}

export function firstSemanticLiteral(
  resource: SemanticResourceSubmission,
  propertyIri: string,
): SemanticLiteral | null {
  const value = semanticValues(resource, propertyIri).find((item) => item.kind === 'LITERAL')
  if (value?.kind === 'LITERAL') {
    return value.literal
  }
  return null
}

export function embeddedResources(
  resource: SemanticResourceSubmission,
  propertyIri: string,
): SemanticResourceSubmission[] {
  const result: SemanticResourceSubmission[] = []
  for (const value of semanticValues(resource, propertyIri)) {
    if (value.kind === 'EMBEDDED_RESOURCE') {
      result.push(value.resource)
    }
  }
  return result
}

export function setEmbeddedResources(
  resource: SemanticResourceSubmission,
  propertyIri: string,
  values: SemanticResourceSubmission[],
): void {
  if (!values.length) {
    Reflect.deleteProperty(resource.properties, propertyIri)
    return
  }
  resource.properties[propertyIri] = values.map((item) => ({
    kind: 'EMBEDDED_RESOURCE',
    resource: item,
  }))
}

export function evaluateSemanticCondition(
  condition: SemanticCondition | null | undefined,
  resource: SemanticResourceSubmission,
): boolean {
  if (!condition) {
    return true
  }
  if (condition.operator === 'CLASS_EQUALS') {
    return resource.classIri === condition.value
  }

  if (condition.operator === 'AND') {
    return condition.conditions.every((item) => evaluateSemanticCondition(item, resource))
  }
  if (condition.operator === 'OR') {
    return condition.conditions.some((item) => evaluateSemanticCondition(item, resource))
  }
  if (condition.operator === 'NOT') {
    return !evaluateSemanticCondition(condition.condition, resource)
  }

  if (!('propertyIri' in condition)) {
    return false
  }
  const values = semanticValues(resource, condition.propertyIri).flatMap((item) => {
    if (item.kind === 'LITERAL') {
      return [item.literal]
    }
    if (item.kind === 'REFERENCE') {
      return [item.referenceIri]
    }
    return []
  })

  if (condition.operator === 'EXISTS') {
    return values.length > 0
  }
  if (condition.operator === 'NOT_EXISTS') {
    return values.length === 0
  }

  if (!('value' in condition)) {
    return false
  }
  let expected: SemanticLiteral[] = [condition.value as SemanticLiteral]
  if (Array.isArray(condition.value)) {
    expected = condition.value
  }
  const matches = values.some((value) => expected.includes(value))
  if (condition.operator === 'NOT_EQUALS') {
    return !matches
  }
  return matches
}

function flattenCompiledNodes(nodes: CompiledFormNode[]): CompiledFormNode[] {
  return nodes.flatMap((node) => [node, ...flattenCompiledNodes(node.children)])
}

function directCompiledPropertyNodes(nodes: CompiledFormNode[]): CompiledFormNode[] {
  return nodes.flatMap((node) => {
    if (node.type === 'PROPERTY' || node.type === 'RELATION') {
      return [node]
    }
    return directCompiledPropertyNodes(node.children)
  })
}

export function findCompiledNode(nodes: CompiledFormNode[], key: string): CompiledFormNode | undefined {
  for (const node of nodes) {
    if (node.key === key) {
      return node
    }
    const child = findCompiledNode(node.children, key)
    if (child) {
      return child
    }
  }
}

export function semanticDisplayValue(
  resource: SemanticResourceSubmission,
  propertyIri: string | null | undefined,
): string {
  if (!propertyIri) {
    return ''
  }
  const value = semanticValues(resource, propertyIri)[0]
  if (!value) {
    return ''
  }
  if (value.kind === 'LITERAL') {
    return String(value.literal)
  }
  if (value.kind === 'REFERENCE') {
    return value.referenceIri
  }
  return value.resource.id || ''
}

export function aggregateReferenceOptions(
  nodes: CompiledFormNode[],
  root: SemanticResourceSubmission,
): Record<string, SemanticOption[]> {
  const targets = flattenCompiledNodes(nodes).filter(isAggregateReferenceNode)
  const result: Record<string, SemanticOption[]> = {}
  for (const target of targets) {
    const propertyIri = target.propertyIri || target.semantic?.iri
    if (!propertyIri) {
      continue
    }
    const options = new Map<string, SemanticOption>()
    for (const current of result[propertyIri] || []) {
      options.set(current.iri || current.value, current)
    }
    for (const candidate of referenceCandidatesFor(target, nodes, root)) {
      options.set(candidate.iri || candidate.value, candidate)
    }
    result[propertyIri] = [...options.values()]
  }
  return result
}

function referenceCandidatesFor(
  target: CompiledFormNode,
  nodes: CompiledFormNode[],
  root: SemanticResourceSubmission,
): SemanticOption[] {
  const targetClasses = relationClasses(target)
  const candidates = new Map<string, SemanticOption>()
  collectCandidates(nodes, root, targetClasses, candidates)
  return [...candidates.values()]
}

function collectCandidates(
  nodes: CompiledFormNode[],
  resource: SemanticResourceSubmission,
  targetClasses: Set<string>,
  candidates: Map<string, SemanticOption>,
): void {
  for (const node of nodes) {
    if (node.type !== 'PROPERTY' && node.type !== 'RELATION') {
      collectCandidates(node.children, resource, targetClasses, candidates)
      continue
    }
    if (node.type !== 'RELATION') {
      continue
    }
    const propertyIri = node.propertyIri || node.semantic?.iri
    if (!propertyIri) {
      continue
    }
    const values = resource.properties[propertyIri] || []
    for (const value of values) {
      if (value.kind === 'EMBEDDED_RESOURCE') {
        addEmbeddedCandidate(node, value.resource, targetClasses, candidates)
        collectCandidates(node.children, value.resource, targetClasses, candidates)
        continue
      }
      if (
        value.kind === 'REFERENCE' &&
        isAvailableReferenceSource(node) &&
        relationMatchesTarget(node, targetClasses)
      ) {
        addReferenceCandidate(node, value.referenceIri, candidates)
      }
    }
  }
}

function addEmbeddedCandidate(
  node: CompiledFormNode,
  resource: SemanticResourceSubmission,
  targetClasses: Set<string>,
  candidates: Map<string, SemanticOption>,
): void {
  if (!resource.id || (targetClasses.size && !targetClasses.has(resource.classIri))) {
    return
  }
  let label = semanticDisplayValue(resource, node.semantic?.displayPropertyIri)
  if (!label) {
    label = firstResourceLiteral(resource)
  }
  if (!label) {
    label = resource.id
  }
  candidates.set(resource.id, { iri: resource.id, value: resource.id, label })
}

function firstResourceLiteral(resource: SemanticResourceSubmission): string {
  for (const values of Object.values(resource.properties)) {
    for (const value of values) {
      if (value.kind === 'LITERAL' && String(value.literal).trim()) {
        return String(value.literal)
      }
    }
  }
  return ''
}

function addReferenceCandidate(
  node: CompiledFormNode,
  referenceIri: string,
  candidates: Map<string, SemanticOption>,
): void {
  const option = (node.semantic?.options || []).find((item) => (item.iri || item.value) === referenceIri)
  let label = localName(referenceIri)
  if (option?.label) {
    label = option.label
  }
  candidates.set(referenceIri, {
    iri: referenceIri,
    value: referenceIri,
    label,
    description: option?.description,
  })
}

function relationMatchesTarget(node: CompiledFormNode, targetClasses: Set<string>): boolean {
  if (!targetClasses.size) {
    return true
  }
  for (const classIri of relationClasses(node)) {
    if (targetClasses.has(classIri)) {
      return true
    }
  }
  return false
}

function relationClasses(node: CompiledFormNode): Set<string> {
  const result = new Set<string>()
  const rangeClassIri = node.semantic?.rangeClassIri
  if (rangeClassIri) {
    result.add(rangeClassIri)
  }
  for (const allowed of node.semantic?.allowedClasses || []) {
    result.add(allowed.iri)
  }
  return result
}

function isAvailableReferenceSource(node: CompiledFormNode): boolean {
  const ownership = node.ownership || node.semantic?.ownership
  if (ownership !== 'REFERENCE') {
    return false
  }
  return !isAggregateReferenceNode(node)
}

export function removeDanglingAggregateReferences(
  nodes: CompiledFormNode[],
  root: SemanticResourceSubmission,
): SemanticResourceSubmission {
  const candidatesByProperty = aggregateReferenceOptions(nodes, root)
  return cleanAggregateResource(nodes, root, candidatesByProperty)
}

function cleanAggregateResource(
  nodes: CompiledFormNode[],
  resource: SemanticResourceSubmission,
  candidatesByProperty: Record<string, SemanticOption[]>,
): SemanticResourceSubmission {
  const properties = { ...resource.properties }
  cleanAggregateNodes(nodes, properties, candidatesByProperty)
  return { ...resource, properties }
}

function cleanAggregateNodes(
  nodes: CompiledFormNode[],
  properties: Record<string, SemanticValueSubmission[]>,
  candidatesByProperty: Record<string, SemanticOption[]>,
): void {
  for (const node of nodes) {
    if (node.type !== 'RELATION' && node.type !== 'PROPERTY') {
      cleanAggregateNodes(node.children, properties, candidatesByProperty)
      continue
    }
    if (node.type !== 'RELATION') {
      continue
    }
    const propertyIri = node.propertyIri || node.semantic?.iri
    if (!propertyIri) {
      continue
    }
    const values = properties[propertyIri] || []
    if (isAggregateReferenceNode(node)) {
      const allowed = new Set(
        (candidatesByProperty[propertyIri] || []).map((option) => option.iri || option.value),
      )
      properties[propertyIri] = values.filter(
        (value) => value.kind !== 'REFERENCE' || allowed.has(value.referenceIri),
      )
      continue
    }
    properties[propertyIri] = values.map((value) => {
      if (value.kind !== 'EMBEDDED_RESOURCE') {
        return value
      }
      return {
        ...value,
        resource: cleanAggregateResource(node.children, value.resource, candidatesByProperty),
      }
    })
  }
}

function isAggregateReferenceNode(node: CompiledFormNode): boolean {
  if (node.type !== 'RELATION') {
    return false
  }
  const source = node.catalogSource || node.semantic?.catalogSource
  return source?.trim().toLocaleUpperCase() === 'AGGREGATE'
}

export function collectSemanticResources(resource: SemanticResourceSubmission): SemanticResourceSubmission[] {
  const nested: SemanticResourceSubmission[] = []
  for (const values of Object.values(resource.properties)) {
    for (const value of values) {
      if (value.kind === 'EMBEDDED_RESOURCE') {
        nested.push(...collectSemanticResources(value.resource))
      }
    }
  }
  return [resource, ...nested]
}

export function localName(iri: string | null | undefined): string {
  if (!iri) {
    return ''
  }
  const clean = iri.replace(/[<>]/g, '')
  return clean.split(/[/#]/).pop() || clean.split(':').pop() || clean
}
