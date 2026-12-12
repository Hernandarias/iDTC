import type { Content, StyleDictionary, TDocumentDefinitions } from 'pdfmake/interfaces'

import { resolveAppearance } from '#shared/appearance'
import type { CompiledForm, CompiledFormNode } from '~/types/forms'
import type { SemanticResourceSubmission, SemanticValueSubmission } from '~/types/semantic'
import {
  localizedNodeDescription,
  localizedNodeItemLabel,
  localizedNodeTitle,
} from '~/utils/form-node-localization'
import { formatSemanticValues } from '~/utils/form-value-formatter'
import { aggregateReferenceOptions } from '~/utils/semantic-form'

type PdfMakeModule = typeof import('pdfmake/build/pdfmake')

interface PdfFontsModule {
  default?: Record<string, string>
  pdfMake?: {
    vfs?: Record<string, string>
  }
}

interface PdfRenderContext {
  selectedKeys: Set<string>
  locale: string
  options: PdfExportOptions
  labelMap: Map<string, string>
  primaryColor: string
}

let pdfMakeInstance: PdfMakeModule | null = null

async function getPdfMake(): Promise<PdfMakeModule> {
  if (pdfMakeInstance) {
    return pdfMakeInstance
  }

  const pdfMakeModule = await import('pdfmake/build/pdfmake')
  const pdfFontsModule = (await import('pdfmake/build/vfs_fonts')) as unknown as PdfFontsModule

  const importedModule = pdfMakeModule as unknown as { default?: PdfMakeModule }
  let resolvedPdfMake: PdfMakeModule = pdfMakeModule
  if (importedModule.default) {
    resolvedPdfMake = importedModule.default
  }

  let vfs: Record<string, string> = {}
  if (pdfFontsModule.default) {
    vfs = pdfFontsModule.default
  } else if (pdfFontsModule.pdfMake && pdfFontsModule.pdfMake.vfs) {
    vfs = pdfFontsModule.pdfMake.vfs
  }

  resolvedPdfMake.addVirtualFileSystem(vfs)
  pdfMakeInstance = resolvedPdfMake
  return pdfMakeInstance
}

export interface PdfExportOptions {
  form: CompiledForm
  submission: SemanticResourceSubmission
  selectedNodeKeys: Set<string>
  title: string
  subtitle?: string
  locale?: string
  t: (key: string, values?: Record<string, unknown>) => string
  resourceId?: string
  includeDescriptions?: boolean
  pageBreakPerTab?: boolean
  appearance?: { primary?: string; [key: string]: unknown }
  viewerWindow?: Window
}

function getFirstResourceLiteral(resource: SemanticResourceSubmission): string {
  for (const values of Object.values(resource.properties)) {
    for (const value of values) {
      if (value.kind === 'LITERAL' && value.literal !== null && value.literal !== undefined) {
        const text = String(value.literal).trim()
        if (text) {
          return text
        }
      }
    }
  }
  return ''
}

function buildResourceLabelMap(
  nodes: CompiledFormNode[],
  root: SemanticResourceSubmission,
): Map<string, string> {
  const labelMap = new Map<string, string>()

  const aggregateMap = aggregateReferenceOptions(nodes, root)
  for (const options of Object.values(aggregateMap)) {
    for (const option of options) {
      if (option.label) {
        if (option.value) {
          labelMap.set(String(option.value), option.label)
        }
        if (option.iri) {
          labelMap.set(option.iri, option.label)
        }
      }
    }
  }

  function collectNodeOptions(nodeList: CompiledFormNode[]) {
    for (const node of nodeList) {
      if (node.semantic?.options) {
        for (const option of node.semantic.options) {
          if (option.label) {
            if (option.value) {
              labelMap.set(String(option.value), option.label)
            }
            if (option.iri) {
              labelMap.set(option.iri, option.label)
            }
          }
        }
      }
      if (node.semantic?.allowedClasses) {
        for (const allowedClass of node.semantic.allowedClasses) {
          if (allowedClass.iri && allowedClass.label) {
            labelMap.set(allowedClass.iri, allowedClass.label)
          }
        }
      }
      if (node.children && node.children.length > 0) {
        collectNodeOptions(node.children)
      }
    }
  }
  collectNodeOptions(nodes)

  function collectEmbeddedLabels(embeddedResource: SemanticResourceSubmission) {
    if (embeddedResource.id && !labelMap.has(embeddedResource.id)) {
      let label = getFirstResourceLiteral(embeddedResource)
      if (!label) {
        label = embeddedResource.id
      }
      labelMap.set(embeddedResource.id, label)
    }
    for (const propertyValues of Object.values(embeddedResource.properties)) {
      for (const value of propertyValues) {
        if (value.kind === 'EMBEDDED_RESOURCE' && value.resource) {
          collectEmbeddedLabels(value.resource)
        }
      }
    }
  }
  collectEmbeddedLabels(root)

  return labelMap
}

function resolveNodeTitle(node: CompiledFormNode, locale: string): string {
  let title = localizedNodeTitle(node, locale)
  if (!title.trim() && node.semantic?.label) {
    title = node.semantic.label
  }
  if (!title.trim() && node.propertyIri) {
    if (node.propertyIri.includes('#')) {
      title = node.propertyIri.split('#')[1] || node.key
    } else {
      title = node.propertyIri.split('/').pop() || node.key
    }
  }
  return title
}

function buildTabBlock(
  node: CompiledFormNode,
  nodeTitle: string,
  nodeDescription: string,
  submission: SemanticResourceSubmission,
  context: PdfRenderContext,
  tabIndex: number,
): Content[] {
  const tabBlock: Content[] = []
  if (context.options.pageBreakPerTab && tabIndex > 0) {
    tabBlock.push({ text: '', pageBreak: 'before' })
  }

  tabBlock.push({
    text: nodeTitle.toUpperCase(),
    style: 'tabTitle',
  })

  if (context.options.includeDescriptions && nodeDescription) {
    tabBlock.push({
      text: nodeDescription,
      style: 'tabDescription',
    })
  }

  tabBlock.push({
    canvas: [
      {
        type: 'line',
        x1: 0,
        y1: 4,
        x2: 515,
        y2: 4,
        lineWidth: 1.5,
        lineColor: context.primaryColor,
      },
    ],
    margin: [0, 2, 0, 14],
  })

  if (node.children && node.children.length > 0) {
    tabBlock.push(...buildPdfContent(node.children, submission, context))
  }

  return tabBlock
}

function buildContainerBlock(
  node: CompiledFormNode,
  nodeTitle: string,
  nodeDescription: string,
  submission: SemanticResourceSubmission,
  context: PdfRenderContext,
): Content {
  const isSection = node.type === 'SECTION'
  let titleStyle = 'groupTitle'
  let descriptionStyle = 'groupDescription'
  let margin: [number, number, number, number] = [0, 4, 0, 4]
  if (isSection) {
    titleStyle = 'sectionTitle'
    descriptionStyle = 'sectionDescription'
    margin = [0, 8, 0, 6]
  }

  const block: Content[] = []
  if (nodeTitle) {
    block.push({
      text: nodeTitle,
      style: titleStyle,
    })
  }
  if (context.options.includeDescriptions && nodeDescription) {
    block.push({
      text: nodeDescription,
      style: descriptionStyle,
    })
  }
  if (node.children && node.children.length > 0) {
    block.push(...buildPdfContent(node.children, submission, context))
  }

  return {
    stack: block,
    margin,
  }
}

function buildPropertyRow(
  node: CompiledFormNode,
  nodeTitle: string,
  nodeDescription: string,
  submission: SemanticResourceSubmission,
  context: PdfRenderContext,
): Content {
  const propertyIri = node.propertyIri || ''
  const values = submission.properties[propertyIri] || []
  const formattedValue = formatSemanticValues(
    values,
    node.semantic,
    context.locale,
    context.labelMap,
    context.options.t,
  )

  const propertyLabelBlock: Content[] = [{ text: nodeTitle, style: 'propertyLabel' }]
  if (context.options.includeDescriptions && nodeDescription) {
    propertyLabelBlock.push({
      text: nodeDescription,
      style: 'propertyDescription',
    })
  }

  return {
    table: {
      widths: [180, '*'],
      body: [[{ stack: propertyLabelBlock }, { text: formattedValue, style: 'propertyValue' }]],
    },
    layout: {
      hLineWidth: (rowIndex: number) => {
        if (rowIndex === 1) {
          return 0.5
        }
        return 0
      },
      vLineWidth: () => 0,
      hLineColor: () => '#e2e8f0',
      paddingTop: () => 4,
      paddingBottom: () => 4,
      paddingLeft: () => 0,
      paddingRight: () => 0,
    },
    margin: [0, 1, 0, 2],
  }
}

function buildEmbeddedCard(
  node: CompiledFormNode,
  embeddedResource: SemanticResourceSubmission,
  itemLabel: string,
  itemIndex: number,
  showItemIndex: boolean,
  context: PdfRenderContext,
): Content {
  const itemContent: Content[] = []
  if (showItemIndex) {
    itemContent.push({
      text: `${itemLabel} #${itemIndex}`.toUpperCase(),
      style: 'cardBadge',
      color: context.primaryColor,
    })
  }

  const resourceTypeLabel = context.labelMap.get(embeddedResource.classIri)
  if (resourceTypeLabel && (node.semantic?.allowedClasses?.length ?? 0) > 1) {
    itemContent.push({
      columns: [
        {
          text: context.options.t('forms.runtime.itemType'),
          style: 'propertyLabel',
          width: 180,
        },
        { text: resourceTypeLabel, style: 'propertyValue', width: '*' },
      ],
      columnGap: 8,
      margin: [0, 0, 0, 5],
    })
  }

  if (node.children && node.children.length > 0) {
    itemContent.push(...buildPdfContent(node.children, embeddedResource, context))
  }

  return {
    table: {
      widths: ['*'],
      body: [
        [
          {
            stack: itemContent,
            fillColor: '#fafbfc',
          },
        ],
      ],
    },
    layout: {
      hLineWidth: () => 0.5,
      vLineWidth: () => 0.5,
      hLineColor: () => '#cbd5e1',
      vLineColor: () => '#cbd5e1',
      paddingTop: () => 6,
      paddingBottom: () => 6,
      paddingLeft: () => 8,
      paddingRight: () => 8,
    },
    margin: [0, 4, 0, 6],
  }
}

function buildRelationBlock(
  node: CompiledFormNode,
  nodeTitle: string,
  nodeDescription: string,
  submission: SemanticResourceSubmission,
  context: PdfRenderContext,
): Content {
  const relationBlock: Content[] = []
  if (nodeTitle) {
    relationBlock.push({
      text: nodeTitle,
      style: 'relationTitle',
    })
  }
  if (context.options.includeDescriptions && nodeDescription) {
    relationBlock.push({
      text: nodeDescription,
      style: 'relationDescription',
    })
  }

  const propertyIri = node.propertyIri || ''
  const values = submission.properties[propertyIri] || []
  const embedded = values.flatMap((value) => {
    if (value.kind === 'EMBEDDED_RESOURCE' && value.resource) {
      return [value.resource]
    }
    return []
  })
  const references = values.filter((value: SemanticValueSubmission) => value.kind === 'REFERENCE')

  if (embedded.length > 0) {
    let itemLabel = localizedNodeItemLabel(node, context.locale)
    if (!itemLabel.trim()) {
      itemLabel = nodeTitle
    }

    let itemIndex = 1
    for (const embeddedResource of embedded) {
      relationBlock.push(
        buildEmbeddedCard(node, embeddedResource, itemLabel, itemIndex, embedded.length > 1, context),
      )
      itemIndex++
    }
  } else if (references.length > 0) {
    const formattedReference = formatSemanticValues(
      references,
      node.semantic,
      context.locale,
      context.labelMap,
      context.options.t,
    )
    relationBlock.push({
      text: formattedReference,
      style: 'propertyValue',
    })
  } else {
    let emptyLabel = '—'
    if (context.options.t) {
      emptyLabel = context.options.t('common.notAvailable')
    }
    relationBlock.push({
      text: emptyLabel,
      style: 'emptyText',
    })
  }

  return {
    stack: relationBlock,
    margin: [0, 6, 0, 8],
  }
}

function buildPdfContent(
  nodes: CompiledFormNode[],
  submission: SemanticResourceSubmission,
  context: PdfRenderContext,
): Content[] {
  const content: Content[] = []

  let tabIndex = 0
  for (const node of nodes) {
    if (!context.selectedKeys.has(node.key)) {
      continue
    }
    if (node.managedBySystem && node.hiddenWhenManaged) {
      continue
    }

    const nodeTitle = resolveNodeTitle(node, context.locale)
    const nodeDescription = localizedNodeDescription(node, context.locale)

    if (node.type === 'TAB') {
      content.push(...buildTabBlock(node, nodeTitle, nodeDescription, submission, context, tabIndex))
      tabIndex++
    } else if (node.type === 'SECTION' || node.type === 'GROUP') {
      content.push(buildContainerBlock(node, nodeTitle, nodeDescription, submission, context))
    } else if (node.type === 'PROPERTY') {
      content.push(buildPropertyRow(node, nodeTitle, nodeDescription, submission, context))
    } else if (node.type === 'RELATION') {
      content.push(buildRelationBlock(node, nodeTitle, nodeDescription, submission, context))
    }
  }

  return content
}

function createPdfStyles(primaryColor: string): StyleDictionary {
  return {
    mainDocTitle: {
      fontSize: 20,
      bold: true,
      color: '#0f172a',
      margin: [0, 0, 0, 2],
    },
    mainDocSubtitle: {
      fontSize: 11,
      color: '#64748b',
      margin: [0, 0, 0, 4],
    },
    tabTitle: {
      fontSize: 14,
      bold: true,
      color: '#1e293b',
      margin: [0, 8, 0, 2],
    },
    tabDescription: {
      fontSize: 9,
      italics: true,
      color: '#64748b',
      margin: [0, 0, 0, 4],
    },
    sectionTitle: {
      fontSize: 11,
      bold: true,
      color: '#1e293b',
      margin: [0, 6, 0, 2],
    },
    sectionDescription: {
      fontSize: 8.5,
      italics: true,
      color: '#64748b',
      margin: [0, 0, 0, 3],
    },
    groupTitle: {
      fontSize: 10,
      bold: true,
      color: '#334155',
      margin: [0, 4, 0, 2],
    },
    groupDescription: {
      fontSize: 8.5,
      italics: true,
      color: '#64748b',
      margin: [0, 0, 0, 2],
    },
    propertyLabel: {
      fontSize: 9,
      bold: true,
      color: '#475569',
    },
    propertyDescription: {
      fontSize: 8,
      italics: true,
      color: '#94a3b8',
      margin: [0, 1, 0, 0],
    },
    propertyValue: {
      fontSize: 9,
      color: '#0f172a',
    },
    relationTitle: {
      fontSize: 11,
      bold: true,
      color: '#1e293b',
      margin: [0, 4, 0, 2],
    },
    relationDescription: {
      fontSize: 8.5,
      italics: true,
      color: '#64748b',
      margin: [0, 0, 0, 3],
    },
    cardBadge: {
      fontSize: 8,
      bold: true,
      color: primaryColor,
      margin: [0, 0, 0, 4],
    },
    emptyText: {
      fontSize: 8.5,
      italics: true,
      color: '#94a3b8',
    },
  }
}

export function buildPdfDocument(options: PdfExportOptions): TDocumentDefinitions {
  let locale = 'es-UY'
  if (options.locale) {
    locale = options.locale
  }

  const primaryColor = resolveAppearance(options.appearance).primary
  const labelMap = buildResourceLabelMap(options.form.nodes, options.submission)

  const content: Content[] = [
    {
      text: options.title,
      style: 'mainDocTitle',
    },
  ]

  if (options.subtitle) {
    content.push({
      text: options.subtitle,
      style: 'mainDocSubtitle',
    })
  }

  content.push({
    canvas: [
      {
        type: 'line',
        x1: 0,
        y1: 8,
        x2: 515,
        y2: 8,
        lineWidth: 1.5,
        lineColor: primaryColor,
      },
    ],
    margin: [0, 0, 0, 16],
  })

  const renderContext: PdfRenderContext = {
    selectedKeys: options.selectedNodeKeys,
    locale,
    options,
    labelMap,
    primaryColor,
  }
  content.push(...buildPdfContent(options.form.nodes, options.submission, renderContext))

  let subject = options.title
  if (options.subtitle) {
    subject = options.subtitle
  }

  return {
    info: {
      title: options.title,
      subject,
      author: 'iDTC',
      creator: 'iDTC',
      producer: 'iDTC',
    },
    pageSize: 'A4',
    pageMargins: [40, 45, 40, 45],
    content,
    styles: createPdfStyles(primaryColor),
    defaultStyle: {
      fontSize: 9,
      lineHeight: 1.25,
      color: '#0f172a',
    },
  }
}

export async function exportFormToPdf(
  options: PdfExportOptions,
  action: 'open' | 'download' = 'download',
): Promise<void> {
  const pdfMake = await getPdfMake()
  const pdf = pdfMake.createPdf(buildPdfDocument(options))

  if (action === 'open') {
    await pdf.open(options.viewerWindow)
  } else {
    await pdf.download(formatPdfFilename(options.title, options.t('common.document')))
  }
}

export function formatPdfFilename(title: string, fallbackTitle: string, now = new Date()): string {
  const year = now.getFullYear()
  const month = String(now.getMonth() + 1).padStart(2, '0')
  const day = String(now.getDate()).padStart(2, '0')
  const hours = String(now.getHours()).padStart(2, '0')
  const minutes = String(now.getMinutes()).padStart(2, '0')
  const seconds = String(now.getSeconds()).padStart(2, '0')
  const datetime = `${year}${month}${day}_${hours}${minutes}${seconds}`

  let normalized = (title || '')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/[^A-Za-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')

  if (!normalized) {
    normalized = fallbackTitle
  }

  return `${normalized}_${datetime}.pdf`
}
