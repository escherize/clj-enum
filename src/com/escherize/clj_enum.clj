(ns com.escherize.clj-enum
  (:require [malli.core :as m]))

;; ── Helpers ───────────────────────────────────────────────────────────

(defn- schema-variants
  "Extract the dispatch keys from a malli :multi schema."
  [schema]
  (mapv first (m/children schema)))

(defn- schema-dispatch
  "Extract the dispatch function from a malli :multi schema's properties."
  [schema]
  (-> schema m/properties :dispatch))

(defn- check-exhaustive!
  "Throw if `provided` branches don't exactly cover `expected` variants.
  Produces a detailed error message showing missing and/or unexpected branches."
  [context expected provided]
  (let [expected-set (set expected)
        provided-set (set provided)
        missing      (vec (remove provided-set expected))
        extra        (vec (remove expected-set provided))]
    (when (or (seq missing) (seq extra))
      (throw
        (ex-info
          (str "Exhaustiveness error"
               (when context (str " in " context)) ":"
               (when (seq missing)
                 (str "\n  Missing branches:     " (pr-str missing)))
               (when (seq extra)
                 (str "\n  Unexpected branches:  " (pr-str extra)))
               "\n  Enum variants:        " (pr-str (vec expected))
               "\n  Provided branches:    " (pr-str (vec provided)))
          {:expected (vec expected)
           :provided (vec provided)
           :missing  missing
           :extra    extra})))))

;; ── Core API ──────────────────────────────────────────────────────────

(defn enum
  "Create an enum from a malli :multi schema.
  Returns a map with :schema, :variants, and :dispatch-fn."
  [schema]
  {:schema      schema
   :variants    (schema-variants schema)
   :dispatch-fn (schema-dispatch schema)})

(defn match
  "Create an exhaustive match function over an enum.

  `enum-val`    - an enum (as returned by `enum`)
  `handler-map` - a map of variant-key -> (fn [value] ...)

  Throws at creation time if handler-map doesn't exactly cover the enum's variants.
  The returned fn carries its handlers as metadata for later extension."
  [enum-val handler-map]
  (let [{:keys [variants dispatch-fn]} enum-val]
    (check-exhaustive! nil variants (vec (keys handler-map)))
    (with-meta
      (fn [value]
        (let [branch  (dispatch-fn value)
              handler (get handler-map branch)]
          (if handler
            (handler value)
            (throw (ex-info
                     (str "No handler for variant " (pr-str branch) "."
                          "\n  This enum may have been extended after this match was created."
                          "\n  Handled variants: " (pr-str (vec (keys handler-map)))
                          "\n  Hint: use extend-match to add a handler for " (pr-str branch) ".")
                     {:branch  branch
                      :handled (vec (keys handler-map))})))))
      {::handlers    handler-map
       ::dispatch-fn dispatch-fn
       ::enum        enum-val})))

(defn extend-enum
  "Return a new enum with additional variant schemas appended.

  (extend-enum my-enum
    [:bird [:map [:can-talk? :boolean]]]
    [:fish [:map]])"
  [enum-val & variant-schemas]
  (let [{:keys [schema]} enum-val
        children     (m/children schema)
        props        (m/properties schema)
        new-children (into (vec children) variant-schemas)
        new-schema   (into [:multi props] new-children)]
    (assoc enum-val
           :schema   new-schema
           :variants (schema-variants new-schema))))

(defn extend-match
  "Return a new match function with additional handlers merged in.
  Re-checks exhaustiveness against the given (possibly extended) enum.

  (extend-match extended-pet pet-noise
    {:bird (fn [_] \"tweet\")})"
  [enum-val match-fn new-handler-map]
  (let [old-handlers (::handlers (meta match-fn))
        combined     (merge old-handlers new-handler-map)]
    (match enum-val combined)))

;; ── Convenience Macros ────────────────────────────────────────────────

(defmacro defenum
  "Define a var holding an enum backed by a malli :multi schema.

  (defenum Pet
    [:multi {:dispatch :type}
     [:dog [:map [:good-dog? :boolean]]]
     [:cat [:map [:temperment [:enum :nice :mean]]]]])"
  [name schema-form]
  `(def ~name (enum ~schema-form)))

(defmacro defmatch
  "Define an exhaustive match function over an enum.
  Fails at load time if branches don't cover the enum exactly.

  (defmatch pet-noise Pet
    :dog (fn [{:keys [good-dog?]}] (if good-dog? \"good dog.\" \"bad dog.\"))
    :cat (fn [{:keys [temperment]}] (str \"kitty is \" (name temperment))))"
  [name enum-sym & pairs]
  (assert (even? (count pairs)) "defmatch requires pairs of variant-key handler-fn")
  `(def ~name (match ~enum-sym (array-map ~@pairs))))

(defmacro extend-enum!
  "Extend a defenum'd var in place with new variant schemas.

  (extend-enum! Pet
    [:bird [:map [:can-talk? :boolean]]])"
  [enum-sym & variant-schemas]
  `(alter-var-root (var ~enum-sym)
                   (fn [old#] (extend-enum old# ~@variant-schemas))))

(defmacro extend-match!
  "Extend a defmatch'd var in place with new handlers.
  Re-checks exhaustiveness against the given enum.

  (extend-match! pet-noise Pet
    :bird (fn [_] \"tweet\"))"
  [match-sym enum-sym & pairs]
  (assert (even? (count pairs)) "extend-match! requires pairs of variant-key handler-fn")
  `(alter-var-root (var ~match-sym)
                   (fn [old#] (extend-match ~enum-sym old# (array-map ~@pairs)))))

;; ── Backward Compatibility ───────────────────────────────────────────

(defmacro match-maker
  "Legacy API. Prefer defenum + defmatch.

  Takes a malli :multi schema and pairs of dispatch-value -> handler-fn.
  Returns a function that dispatches on the schema's dispatch key."
  [schema & pairs]
  (assert (even? (count pairs)) "match-maker requires an even number of forms")
  `(match (enum ~schema) (array-map ~@pairs)))
