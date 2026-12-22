# R8 rules for Glance widgets, applied to every app (they do nothing in an app without widgets).
# They used to be copied into each widget app, and Health and Podcasts were missed: ticking a habit
# from Health's widget did nothing from 1.1.0 to 1.6.1. scripts/check-widget-callbacks.sh checks the
# built APKs in CI.

# Glance identifies a widget by its GlanceAppWidget class name: it stores the name per receiver
# and finds widget ids by it (getGlanceIds, updateAll). R8 merged AgendaWidget, MonthWidget and
# DateWidget into one class, so all three had the same name and updating the agenda also redrew
# the month widget as an agenda (Calendar 0.5.0). Keep each class, and its name stable across
# releases (the name is persisted on the device).
-keep class * extends androidx.glance.appwidget.GlanceAppWidget

# Glance creates an action callback by reflection (from its class name, with its no-argument
# constructor) when it's tapped. Glance's own rules keep the class but not the constructor, so R8
# dropped it as unused: the month widget's arrows did nothing in Calendar 0.5.0 and 0.5.1.
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
