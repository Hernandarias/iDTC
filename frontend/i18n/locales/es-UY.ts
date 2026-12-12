import admin from './es-UY/admin.json'
import ai from './es-UY/ai.json'
import auth from './es-UY/auth.json'
import common from './es-UY/common.json'
import deliveries from './es-UY/deliveries.json'
import deliveryErrors from './es-UY/delivery-errors.json'
import forms from './es-UY/forms.json'
import landing from './es-UY/landing.json'
import programErrors from './es-UY/program-errors.json'
import programs from './es-UY/programs.json'
import zotero from './es-UY/zotero.json'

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
