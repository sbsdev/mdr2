(ns mdr2.source-date-test
  (:require
   [babashka.fs :as fs]
   [clojure.data.xml :as xml]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [mdr2.abacus.core :as abacus]
   [mdr2.dtb.xml :as dtb]
   [mdr2.dtbook :as dtbook]
   [mdr2.dtbook.validation :as validation]
   [mdr2.production :as prod]))

(defn- metadata [document]
  (into {} (for [node (tree-seq :content :content document)
                 :let [{:keys [name content]} (:attrs node)]
                 :when name]
             [name content])))

(defn- validate [document production]
  (let [file (fs/file (fs/create-temp-file {:suffix ".xml"}))]
    (try
      (spit file document)
      (validation/validate-metadata file production)
      (finally (fs/delete file)))))

(deftest dtbook-source-date
  (let [book {:title "A book" :language "en" :source_edition "Reprint"}
        undated (prod/parse (abacus/clean-raw-production book))
        dated (-> book
                  (assoc :source_edition "Reprint / 2004")
                  abacus/clean-raw-production
                  prod/parse)
        without-date (dtbook/dtbook undated)
        with-date (dtbook/dtbook dated)
        parse #(metadata (xml/parse-str % :support-dtd false))]
    (testing "an unparseable year does not leave an empty date"
      (is (not (contains? (parse without-date) "dtb:sourceDate")))
      (is (= "Reprint" (get (parse without-date) "dtb:sourceEdition")))
      (is (empty? (validate without-date undated))))
    (testing "a known date is still emitted and checked on upload"
      (is (= "2004-01-01" (get (parse with-date) "dtb:sourceDate")))
      (is (empty? (validate with-date dated)))
      (is (seq (validate without-date (assoc undated :source_date (:source_date dated)))))
      (is (seq (validate with-date (dissoc dated :source_date)))))
    (testing "an older template with an empty date is still accepted"
      (is (empty? (validate (str/replace with-date "2004-01-01" "")
                            (dissoc dated :source_date)))))))

(deftest manifest-source-date
  (let [manifest (xml/parse-str
                  (str "<html xmlns='http://www.w3.org/1999/xhtml'><head>"
                       "<meta name='ncc:sourceDate' content='1999-01-01'/>"
                       "<meta name='dc:title' content='Old title'/>"
                       "</head></html>"))
        book {:title "New title" :encoded_size 123}
        update-meta #(metadata (dtb/update-meta-data manifest % dtb/handle-manifest-node))]
    (is (= {"dc:title" "New title" "ncc:kByteSize" 123}
           (update-meta (assoc book :source_date nil))))
    (is (= "2004-01-01"
           (get (update-meta (prod/parse (assoc book :source_date "2004")))
                "ncc:sourceDate")))))
