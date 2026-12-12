import { readdir, readFile } from 'node:fs/promises'
import { join, relative } from 'node:path'

import { NodeTypes, parse as parseTemplate } from '@vue/compiler-dom'
import { parse } from '@vue/compiler-sfc'

const root = new URL('../', import.meta.url).pathname.replace(/^\/(?:[A-Za-z]:)/, (value) => value.slice(1))
const locales = ['es-UY', 'en', 'pt-BR']
const localeRoot = join(root, 'i18n', 'locales')
const issues = []

async function walk(dir, extension) {
  const result = []
  for (const entry of await readdir(dir, { withFileTypes: true })) {
    const path = join(dir, entry.name)
    if (entry.isDirectory()) {
      result.push(...(await walk(path, extension)))
    } else if (entry.name.endsWith(extension)) {
      result.push(path)
    }
  }
  return result
}

function keys(value, prefix = '') {
  return Object.entries(value).flatMap(([key, item]) => {
    let path = key
    if (prefix) {
      path = `${prefix}.${key}`
    }
    if (item && typeof item === 'object' && !Array.isArray(item)) {
      return keys(item, path)
    }
    return [path]
  })
}

for (const namespace of (await readdir(join(localeRoot, locales[0]))).filter((name) =>
  name.endsWith('.json'),
)) {
  const loaded = await Promise.all(
    locales.map(async (locale) => JSON.parse(await readFile(join(localeRoot, locale, namespace), 'utf8'))),
  )
  const sets = loaded.map((obj) => new Set(keys(obj)))
  for (let i = 0; i < locales.length; i++) {
    for (let j = 0; j < locales.length; j++) {
      if (i === j) {
        continue
      }
      for (const key of sets[i]) {
        if (!sets[j].has(key)) {
          issues.push(`${namespace}: ${key} falta en ${locales[j]}`)
        }
      }
    }
  }
}

const iconClasses = new Set(['material-symbols-rounded', 'material-icons'])
for (const file of await walk(join(root, 'app'), '.vue')) {
  const source = await readFile(file, 'utf8')
  const { descriptor } = parse(source, { filename: file })
  if (!descriptor.template) {
    continue
  }
  const ast = parseTemplate(descriptor.template.content)
  const path = relative(root, file).replaceAll('\\', '/')
  function visit(node, icon = false) {
    if (node.type === NodeTypes.ELEMENT) {
      icon ||= node.props.some(
        (prop) =>
          prop.type === NodeTypes.ATTRIBUTE &&
          prop.name === 'class' &&
          [...iconClasses].some((className) => prop.value?.content.includes(className)),
      )
      for (const prop of node.props) {
        if (prop.type !== NodeTypes.ATTRIBUTE || !prop.value) {
          continue
        }
        if (!['title', 'placeholder', 'aria-label', 'alt'].includes(prop.name)) {
          continue
        }
        const value = prop.value.content.trim()
        if (value && !/^[✦·+\d\s]+$/.test(value)) {
          issues.push(
            `${path}:${descriptor.template.loc.start.line + prop.loc.start.line - 1}: atributo ${prop.name} literal «${value.slice(0, 70)}»`,
          )
        }
      }
    }
    if (node.type === NodeTypes.TEXT && !icon) {
      const value = node.content.replace(/\s+/g, ' ').trim()
      if (value && /[\p{L}]/u.test(value)) {
        issues.push(
          `${path}:${descriptor.template.loc.start.line + node.loc.start.line - 1}: texto literal «${value.slice(0, 70)}»`,
        )
      }
    }
    if ('children' in node && Array.isArray(node.children)) {
      for (const child of node.children) {
        visit(child, icon)
      }
    }
  }
  visit(ast)
}

for (const issue of issues.slice(0, 100)) {
  process.stderr.write(`${issue}\n`)
}
if (issues.length > 100) {
  process.stderr.write(`... y ${issues.length - 100} más\n`)
}
process.stdout.write(`Auditoría i18n: ${issues.length} observaciones.\n`)
if (issues.length) {
  process.exitCode = 1
}
