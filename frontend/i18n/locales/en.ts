import admin from './en/admin.json'
import ai from './en/ai.json'
import auth from './en/auth.json'
import common from './en/common.json'
import deliveries from './en/deliveries.json'
import deliveryErrors from './en/delivery-errors.json'
import forms from './en/forms.json'
import landing from './en/landing.json'
import programErrors from './en/program-errors.json'
import programs from './en/programs.json'
import zotero from './en/zotero.json'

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
