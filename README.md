# com.escherize/clj-enum

ADTs, Tagged Unions, Sum Types, or Rust-like enums, as a clojure function.

Solves the **expression problem**: extend both variants and operations independently, with exhaustiveness checking at load time.

## Usage

### Define an enum and match over it

```clojure
(require '[com.escherize.clj-enum :refer [defenum defmatch]])

;; Define an enum backed by a malli :multi schema
(defenum Pet
  [:multi {:dispatch :type}
   [:dog [:map [:good-dog? :boolean]]]
   [:cat [:map [:temperment [:enum :nice :mean]]]]])

;; Define an exhaustive match (checked at load time — missing/extra branches throw)
(defmatch pet-noise Pet
  :dog (fn [{:keys [good-dog?]}] (if good-dog? "good dog." "bad dog."))
  :cat (fn [{:keys [temperment]}] (str "kitty is " (name temperment))))

(mapv pet-noise
      [{:type :dog :good-dog? true}
       {:type :dog :good-dog? false}
       {:type :cat :temperment :nice}
       {:type :cat :temperment :mean}])
;; => ["good dog." "bad dog." "kitty is nice" "kitty is mean"]
```

### Add a new operation (no existing code touched)

```clojure
(defmatch pet-size Pet
  :dog (constantly :large)
  :cat (constantly :medium))

(pet-size {:type :dog :good-dog? true})
;; => :large
```

### Add a new variant (expression problem — extend the enum)

```clojure
(require '[com.escherize.clj-enum :refer [extend-enum! extend-match!]])

;; Add :bird to the enum
(extend-enum! Pet
  [:bird [:map [:can-talk? :boolean]]])

;; Extend existing operations to handle :bird
(extend-match! pet-noise Pet
  :bird (fn [{:keys [can-talk?]}] (if can-talk? "polly wants a cracker" "tweet")))

(extend-match! pet-size Pet
  :bird (constantly :small))

(pet-noise {:type :bird :can-talk? true})
;; => "polly wants a cracker"
```

### Exhaustiveness errors at load time

```clojure
;; Missing a branch — throws at def time:
(defmatch bad-fn Pet
  :dog (fn [_] "woof"))
;; => ExceptionInfo: Exhaustiveness error:
;;      Missing branches:     [:cat]
;;      Enum variants:        [:dog :cat]
;;      Provided branches:    [:dog]

;; Extra branch — also throws:
(defmatch bad-fn Pet
  :dog (fn [_] "woof")
  :cat (fn [_] "meow")
  :fish (fn [_] "blub"))
;; => ExceptionInfo: Exhaustiveness error:
;;      Unexpected branches:  [:fish]
;;      Enum variants:        [:dog :cat]
;;      Provided branches:    [:dog :cat :fish]
```

### Pure functional style (no mutation)

If you prefer immutable values over mutating vars:

```clojure
(require '[com.escherize.clj-enum :refer [enum match extend-enum extend-match]])

(def my-pet (enum [:multi {:dispatch :type}
                   [:dog [:map [:good-dog? :boolean]]]
                   [:cat [:map [:temperment [:enum :nice :mean]]]]]))

(def my-noise (match my-pet
                {:dog (fn [_] "woof")
                 :cat (fn [_] "meow")}))

;; Extend — returns new values, originals unchanged
(def my-pet-ext (extend-enum my-pet [:bird [:map]]))
(def my-noise-ext (extend-match my-pet-ext my-noise {:bird (fn [_] "tweet")}))
```

### Legacy API

The original `match-maker` macro still works:

```clojure
(require '[com.escherize.clj-enum :refer [match-maker]])

(def pet-noise
  (match-maker PetSchema
               :dog (fn [{:keys [good-dog?]}] (if good-dog? "good dog." "bad dog."))
               :cat (fn [{:keys [temperment]}] (str "kitty is " (name temperment)))))
```

## API Reference

| Form | Description |
|------|-------------|
| `(enum schema)` | Create an enum value from a malli `:multi` schema |
| `(match enum handler-map)` | Create exhaustive dispatch fn (checked at creation time) |
| `(extend-enum enum & variants)` | Return new enum with additional variants |
| `(extend-match enum match-fn handler-map)` | Return new match fn with additional handlers |
| `(defenum Name schema)` | `def` + `enum` |
| `(defmatch Name Enum k fn ...)` | `def` + `match` |
| `(extend-enum! Enum & variants)` | Mutate enum var in place |
| `(extend-match! Match Enum k fn ...)` | Mutate match var in place |
| `(match-maker schema k fn ...)` | Legacy closed-world API |
