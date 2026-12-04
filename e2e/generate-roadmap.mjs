// Roadmap de 100 modules pour le test navigateur : la vraie roadmap (étapes, prérequis, cours rédigés)
// complétée par des cours supplémentaires répartis entre les étapes (même construction que
// backend/src/test/java/com/learnai/support/PerfRoadmap.java).
// Usage : node e2e/generate-roadmap.mjs [total] -> e2e/.generated/perf-roadmap.json
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const HERE = dirname(fileURLToPath(import.meta.url))
export const SOURCE = join(HERE, '../backend/src/main/resources/roadmap/ai-engineer.json')
export const TARGET = join(HERE, '.generated/perf-roadmap.json')

export function withCourses(base, total) {
  const steps = base.steps.map((s) => ({ ...s, courses: [...s.courses] }))
  let count = steps.reduce((n, s) => n + s.courses.length, 0)
  for (let i = 0; count < total; i++, count++) {
    const step = steps[i % steps.length]
    step.courses.push({ id: `${step.id}-extra-${i}`, title: `Extra course ${i}`, summary: 'Load test course.' })
  }
  return { ...base, steps }
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const total = Number(process.argv[2] ?? 100)
  const roadmap = withCourses(JSON.parse(readFileSync(SOURCE, 'utf8')), total)
  mkdirSync(dirname(TARGET), { recursive: true })
  writeFileSync(TARGET, JSON.stringify(roadmap, null, 2))
  console.log(`${TARGET} : ${roadmap.steps.reduce((n, s) => n + s.courses.length, 0)} modules`)
}
