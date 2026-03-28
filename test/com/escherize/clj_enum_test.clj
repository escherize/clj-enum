(ns com.escherize.clj-enum-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer :all]
   [com.escherize.clj-enum :refer :all]))

;; ── Legacy match-maker tests ──────────────────────────────────────────

(def Pets
  [:multi {:dispatch :type}
   [:dog [:map [:good-dog? :boolean]]]
   [:cat [:map [:temperment [:enum :nice :mean]]]]])

(deftest match-maker-basic-dispatch
  (let [pet-noise
        (match-maker Pets
                     :dog (fn [{:keys [good-dog?]}] (if good-dog? "good dog." "bad dog."))
                     :cat (fn [{:keys [temperment]}] (str "kitty is " (name temperment))))]
    (is (= ["good dog." "bad dog." "kitty is nice" "kitty is mean"]
           (mapv pet-noise
                 [{:type :dog :good-dog? true}
                  {:type :dog :good-dog? false}
                  {:type :cat :temperment :nice}
                  {:type :cat :temperment :mean}])))))

(deftest match-maker-missing-branch-error
  (let [PetsWithBird [:multi {:dispatch :type}
                      [:dog [:map [:good-dog? :boolean]]]
                      [:cat [:map [:temperment [:enum :nice :mean]]]]
                      [:bird [:map]]]]
    (let [{:keys [missing extra]} (try (match-maker PetsWithBird
                                         :dog (fn [_] nil)
                                         :cat (fn [_] nil))
                                       (catch Exception e (ex-data e)))]
      (is (= [:bird] missing))
      (is (= [] extra)))))

(deftest match-maker-extra-branch-error
  (let [{:keys [missing extra]}
        (try (match-maker Pets
               :dog (fn [_] nil)
               :cat (fn [_] nil)
               :fish (fn [_] nil))
             (catch Exception e (ex-data e)))]
    (is (= [] missing))
    (is (= [:fish] extra))))

;; ── Expression problem tests ─────────────────────────────────────────

(defenum Pet
  [:multi {:dispatch :type}
   [:dog [:map [:good-dog? :boolean]]]
   [:cat [:map [:temperment [:enum :nice :mean]]]]])

(defmatch pet-noise Pet
  :dog (fn [{:keys [good-dog?]}] (if good-dog? "good dog." "bad dog."))
  :cat (fn [{:keys [temperment]}] (str "kitty is " (name temperment))))

(defmatch pet-size Pet
  :dog (constantly :large)
  :cat (constantly :medium))

(deftest defmatch-basic-dispatch
  (is (= ["good dog." "bad dog." "kitty is nice" "kitty is mean"]
         (mapv pet-noise
               [{:type :dog :good-dog? true}
                {:type :dog :good-dog? false}
                {:type :cat :temperment :nice}
                {:type :cat :temperment :mean}]))))

(deftest defmatch-multiple-operations
  (testing "Can define multiple operations over the same enum"
    (is (= :large (pet-size {:type :dog :good-dog? true})))
    (is (= :medium (pet-size {:type :cat :temperment :nice})))))

(deftest defmatch-exhaustiveness-at-def-time
  (testing "Missing branch fails at def time"
    (let [{:keys [missing]} (try (match Pet {:dog (fn [_] nil)})
                                 (catch Exception e (ex-data e)))]
      (is (= [:cat] missing))))
  (testing "Extra branch fails at def time"
    (let [{:keys [extra]} (try (match Pet {:dog (fn [_] nil)
                                           :cat (fn [_] nil)
                                           :bird (fn [_] nil)})
                               (catch Exception e (ex-data e)))]
      (is (= [:bird] extra)))))

;; ── Extending the enum (adding new variants) ─────────────────────────

(deftest extend-enum-and-match
  (testing "Extend enum with new variant, then extend match"
    (let [ExtPet    (extend-enum Pet [:bird [:map [:can-talk? :boolean]]])
          pet-noise2 (extend-match ExtPet pet-noise
                       {:bird (fn [{:keys [can-talk?]}]
                                (if can-talk? "polly wants a cracker" "tweet"))})]
      (is (= "tweet"
             (pet-noise2 {:type :bird :can-talk? false})))
      (is (= "polly wants a cracker"
             (pet-noise2 {:type :bird :can-talk? true})))
      ;; original still works
      (is (= "good dog."
             (pet-noise2 {:type :dog :good-dog? true})))))

  (testing "extend-match without covering new variant fails"
    (let [ExtPet (extend-enum Pet [:bird [:map]])]
      (is (thrown-with-msg? Exception #"Missing branches"
            (extend-match ExtPet pet-noise {}))))))

;; ── Extending in place with macros ───────────────────────────────────

(defenum Shape
  [:multi {:dispatch :kind}
   [:circle [:map [:radius :int]]]
   [:rect [:map [:w :int] [:h :int]]]])

(defmatch area Shape
  :circle (fn [{:keys [radius]}] (* Math/PI radius radius))
  :rect (fn [{:keys [w h]}] (* w h)))

(deftest extend-in-place
  (is (= (* Math/PI 9.0) (area {:kind :circle :radius 3})))
  (is (= 20 (area {:kind :rect :w 4 :h 5})))
  ;; Extend in place
  (extend-enum! Shape [:triangle [:map [:base :int] [:height :int]]])
  (extend-match! area Shape :triangle (fn [{:keys [base height]}] (/ (* base height) 2)))
  (is (= 15 (area {:kind :triangle :base 6 :height 5})))
  ;; Original variants still work
  (is (= 20 (area {:kind :rect :w 4 :h 5}))))

;; ── Error message quality ────────────────────────────────────────────

(deftest error-messages-are-descriptive
  (testing "Missing branch error includes the missing branch names"
    (let [e (try (match Pet {:dog (fn [_] nil)})
                 (catch Exception e e))]
      (is (str/includes? (ex-message e) "Missing branches"))
      (is (str/includes? (ex-message e) "[:cat]"))
      (is (= [:cat] (:missing (ex-data e))))))
  (testing "Extra branch error includes the extra branch names"
    (let [e (try (match Pet {:dog (fn [_] nil)
                             :cat (fn [_] nil)
                             :bird (fn [_] nil)})
                 (catch Exception e e))]
      (is (str/includes? (ex-message e) "Unexpected branches"))
      (is (str/includes? (ex-message e) "[:bird]"))
      (is (= [:bird] (:extra (ex-data e))))))
  (testing "Runtime dispatch to missing handler gives clear error"
    (let [f (match Pet {:dog (fn [_] "woof") :cat (fn [_] "meow")})]
      ;; Simulate an extended enum at runtime by calling with unknown variant
      (let [e (try (f {:type :bird})
                   (catch Exception e e))]
        (is (str/includes? (ex-message e) "No handler for variant"))
        (is (str/includes? (ex-message e) ":bird"))
        (is (str/includes? (ex-message e) "extend-match"))))))
