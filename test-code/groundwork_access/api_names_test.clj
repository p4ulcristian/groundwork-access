(ns groundwork-access.api-names-test
  "The public names of groundwork-access.api. Adding or removing one fails here, so
   the api changes on purpose."
  (:require
   [clojure.test :refer [deftest is]]
   [groundwork-access.api]))

(deftest the-api-names
  (is (= '#{;; who is asking
           settings-shape sessions-table outside-subjects-table sign-in! start-visitor-session! sign-out! sign-out-everywhere! delete-ended-sessions!
           list-sessions end-session!
           device-sign-ins-table start-device-sign-in! find-device-sign-in-to-approve approve-device-sign-in! take-device-sign-in! delete-ended-device-sign-ins!
           add-device! rename-device! find-device list-devices remove-device! sign-in-device!
           find-session-key-of-request make-find-session-step run-as-asker-of-request! run-as-new-visitor!
           tokens-table make-token! list-tokens revoke-token! delete-ended-tokens!
           grants-table session-grants-table make-grant! take-grant! list-grants revoke-grant! delete-ended-grants!
           ;; what may they do
           access-tables access-move-from-v0-7 check-scope-kinds does-action-only-read? list-reads-the-same-for-everyone add-scope!
           add-role! rename-role! set-role-actions! remove-role! list-roles
           add-membership! set-membership-roles! remove-membership! remove-scope!
           list-actions-of-person make-sql-conditions make-access-functions function-files
           put-access-into-handlers put-gates-on-tables find-leaks explain-refusal
           find-views-past-the-gates check-views
           my-actions-answer-shape make-my-actions-handler refusals
           ;; a named system actor
           run-as-system! find-system-leaks}
         (set (keys (ns-publics 'groundwork-access.api))))))
