import admin from './pt-BR/admin.json'
import ai from './pt-BR/ai.json'
import auth from './pt-BR/auth.json'
import common from './pt-BR/common.json'
import deliveries from './pt-BR/deliveries.json'
import deliveryErrors from './pt-BR/delivery-errors.json'
import forms from './pt-BR/forms.json'
import landing from './pt-BR/landing.json'
import programErrors from './pt-BR/program-errors.json'
import programs from './pt-BR/programs.json'
import zotero from './pt-BR/zotero.json'

export default defineI18nLocale(() => ({
  ...common,
  ...auth,
  ...admin,
  ...programs,
  ...deliveries,
  ...forms,
  ...ai,
  ...zotero,
  landing,
  errors: { ...common.errors, ...programErrors.errors, ...deliveryErrors.errors, ...ai.errors },
}))
